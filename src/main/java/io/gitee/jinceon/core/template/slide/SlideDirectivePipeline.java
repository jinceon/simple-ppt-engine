package io.gitee.jinceon.core.template.slide;

import io.gitee.jinceon.core.RenderContext;
import io.gitee.jinceon.core.Scope;
import io.gitee.jinceon.core.template.Directive;
import io.gitee.jinceon.core.template.DirectiveParser;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFSlide;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * slide 级指令管线：按指令类型分阶段执行，而非「一页只命中一个处理器」。
 * S2 结构展开（#for，绑定每页 Scope）→ S3 条件过滤（#if，在各页 Scope 下求值）
 * → S4 自定义 SlideProcessor（按 @Order 互斥匹配）。
 */
public class SlideDirectivePipeline {
    private static final String FOR = "#for";
    private static final String IF = "#if";
    private static final String SLOT = "#slot";
    private static final String DEFAULT_SLOT = "_default";

    private record ForExpression(String collectionExpr, String slotExpr) {}

    private final XMLSlideShow pptx;
    private final List<SlideProcessor> processors;
    private final RenderContext root;
    private final Map<XSLFSlide, RenderContext> pageContexts = new LinkedHashMap<>();
    private final Map<XSLFSlide, List<Directive>> directivesBySlide = new LinkedHashMap<>();

    public SlideDirectivePipeline(XMLSlideShow pptx, List<SlideProcessor> processors, RenderContext root) {
        this.pptx = pptx;
        this.processors = processors;
        this.root = root;
    }

    /** 执行管线，返回每张输出页对应的作用域上下文 */
    public Map<XSLFSlide, RenderContext> execute() {
        Map<XSLFSlide, List<Directive>> initial = new LinkedHashMap<>();
        Map<String, XSLFSlide> slotTable = new LinkedHashMap<>();
        for (XSLFSlide slide : new ArrayList<>(pptx.getSlides())) {
            List<Directive> directives = DirectiveParser.getDirectivesFromNotes(slide);
            initial.put(slide, directives);
            directivesBySlide.put(slide, directives);
            pageContexts.put(slide, root);
            Directive slotDirective = find(directives, SLOT);
            if (slotDirective != null) {
                if (find(directives, FOR) != null || find(directives, IF) != null) {
                    throw new IllegalArgumentException("#slot 模板页不能同时携带 #for 或 #if 指令");
                }
                String name = slotDirective.expression().trim();
                if (slotTable.put(name, slide) != null) {
                    throw new IllegalArgumentException("重复的 #slot 名称: " + name);
                }
            }
        }

        expandForLoops(initial, slotTable);
        evaluateIfs();
        runCustomProcessors();

        List<XSLFSlide> current = pptx.getSlides();
        pageContexts.keySet().removeIf(slide -> !current.contains(slide));
        directivesBySlide.keySet().removeIf(slide -> !current.contains(slide));
        return pageContexts;
    }

    private void expandForLoops(Map<XSLFSlide, List<Directive>> initial,
                                Map<String, XSLFSlide> slotTable) {
        SlidePlan plan = new SlidePlan(pptx);
        slotTable.values().forEach(plan::remove);
        List<XSLFSlide> ownIndexReplacements = new ArrayList<>();

        for (Map.Entry<XSLFSlide, List<Directive>> entry : initial.entrySet()) {
            XSLFSlide slide = entry.getKey();
            if (slotTable.containsValue(slide)) {
                continue;
            }
            Directive forDirective = find(entry.getValue(), FOR);
            if (forDirective == null) {
                continue;
            }
            ForExpression forExpr = splitForExpression(forDirective.expression());
            RenderContext ctx = pageContexts.getOrDefault(slide, root);
            List<Object> items = toList(ctx.eval(forExpr.collectionExpr()));
            List<Directive> remaining = without(entry.getValue(), forDirective);
            if (items.isEmpty()) {
                plan.remove(slide);
                continue;
            }
            boolean hasSlot = forExpr.slotExpr() != null;
            if (hasSlot) {
                // 带 slot 的 #for 页只是调用点，自身不出现在最终输出中
                plan.remove(slide);
            }
            for (int i = 0; i < items.size(); i++) {
                RenderContext pageCtx = ctx.child(Scope.of(Map.of("_index_", i, "_item_", items.get(i))));
                XSLFSlide template = hasSlot
                        ? resolveSlot(forExpr.slotExpr(), pageCtx, i, slotTable)
                        : slide;
                List<Directive> remainingForPage = hasSlot ? List.of() : remaining;
                int index = i;
                if (!hasSlot && i == 0) {
                    pageContexts.put(slide, pageCtx);
                    directivesBySlide.put(slide, remainingForPage);
                    ownIndexReplacements.add(slide);
                } else {
                    int offset = hasSlot ? i : i - 1;
                    plan.insertCopyAfter(slide, template, offset, cloned -> {
                        // 兼容旧模板的 #_index_ 文本替换；副本同时携带自己的作用域与剩余指令
                        ForSlideProcessor.replaceIndex(cloned, index + "");
                        pageContexts.put(cloned, pageCtx);
                        directivesBySlide.put(cloned, remainingForPage);
                    });
                }
            }
        }
        plan.apply();
        // 自身下标最后替换，保证复制时仍含 #_index_
        for (XSLFSlide slide : ownIndexReplacements) {
            ForSlideProcessor.replaceIndex(slide, "0");
        }
    }

    private static ForExpression splitForExpression(String expression) {
        for (int i = 0; i < expression.length(); i++) {
            if (expression.charAt(i) != '|') {
                continue;
            }
            if ((i > 0 && expression.charAt(i - 1) == '|')
                    || (i + 1 < expression.length() && expression.charAt(i + 1) == '|')) {
                continue; // 跳过 SpEL 的 || 逻辑或
            }
            String right = expression.substring(i + 1).trim();
            int eq = right.indexOf('=');
            if (eq < 0 || !"slot".equals(right.substring(0, eq).trim())) {
                throw new IllegalArgumentException("#for 的管道参数应为 slot = <expr>: " + expression);
            }
            return new ForExpression(expression.substring(0, i).trim(), right.substring(eq + 1).trim());
        }
        return new ForExpression(expression.trim(), null);
    }

    private static XSLFSlide resolveSlot(String slotExpr, RenderContext ctx, int index,
                                         Map<String, XSLFSlide> slotTable) {
        Object evaluated = ctx.eval(slotExpr);
        String name = evaluated == null ? "" : String.valueOf(evaluated).trim();
        XSLFSlide template = slotTable.get(name);
        if (template == null && !DEFAULT_SLOT.equals(name)) {
            template = slotTable.get(DEFAULT_SLOT);
        }
        if (template == null) {
            throw new IllegalArgumentException(
                    "未找到 #slot=" + name + " 对应的模板页（_index_=" + index + ", slot=" + slotExpr + "）");
        }
        return template;
    }

    private void evaluateIfs() {
        SlidePlan plan = new SlidePlan(pptx);
        IfSlideProcessor ifProcessor = new IfSlideProcessor();
        for (XSLFSlide slide : new ArrayList<>(pptx.getSlides())) {
            Directive ifDirective = find(directivesBySlide.getOrDefault(slide, List.of()), IF);
            if (ifDirective == null) {
                continue;
            }
            RenderContext ctx = pageContexts.getOrDefault(slide, root);
            Object value = ifProcessor.parseDirective(ifDirective.expression(), ctx);
            if (value == null || Boolean.FALSE.equals(value)) {
                plan.remove(slide);
            }
        }
        plan.apply();
    }

    private void runCustomProcessors() {
        List<SlideProcessor> custom = processors.stream()
                .filter(p -> !(p instanceof IfSlideProcessor) && !(p instanceof ForSlideProcessor))
                .toList();
        for (XSLFSlide slide : new ArrayList<>(pptx.getSlides())) {
            boolean handled = false;
            for (Directive directive : directivesBySlide.getOrDefault(slide, List.of())) {
                for (SlideProcessor processor : custom) {
                    if (processor.supports(directive.name())) {
                        RenderContext ctx = pageContexts.getOrDefault(slide, root);
                        Object context = processor.parseDirective(directive.expression(), ctx);
                        processor.process(slide, context, ctx);
                        handled = true;
                        break;
                    }
                }
                if (handled) {
                    break;
                }
            }
        }
    }

    private static Directive find(List<Directive> directives, String name) {
        for (Directive directive : directives) {
            if (name.equals(directive.name())) {
                return directive;
            }
        }
        return null;
    }

    private static List<Directive> without(List<Directive> directives, Directive excluded) {
        List<Directive> result = new ArrayList<>();
        for (Directive directive : directives) {
            if (directive != excluded) {
                result.add(directive);
            }
        }
        return result;
    }

    private static List<Object> toList(Object collection) {
        if (collection instanceof List<?> list) {
            return new ArrayList<>(list);
        }
        if (collection instanceof Object[] array) {
            return Arrays.asList(array);
        }
        return List.of();
    }
}
