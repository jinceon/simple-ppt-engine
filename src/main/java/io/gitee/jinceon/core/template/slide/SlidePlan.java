package io.gitee.jinceon.core.template.slide;

import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFSlide;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;

/**
 * 统一收集幻灯片增删操作，一次性应用。
 * 以 XSLFSlide 对象引用为锚点，避免边遍历边修改带来的下标漂移；
 * 先插入副本（此时待删模板页仍存活），再从后往前删除。
 */
public class SlidePlan {
    private final XMLSlideShow pptx;
    private final List<XSLFSlide> toRemove = new ArrayList<>();
    private final List<InsertOp> toInsert = new ArrayList<>();

    private record InsertOp(XSLFSlide anchor, XSLFSlide template, int offset, Consumer<XSLFSlide> decorator) {}

    public SlidePlan(XMLSlideShow pptx) {
        this.pptx = pptx;
    }

    public SlidePlan remove(XSLFSlide slide) {
        if (slide != null && !toRemove.contains(slide)) {
            toRemove.add(slide);
        }
        return this;
    }

    /** 在 anchor 之后插入 template 的副本；offset 从 0 开始，用于同一 anchor 的多个副本 */
    public SlidePlan insertCopyAfter(XSLFSlide anchor, XSLFSlide template, int offset,
                                     Consumer<XSLFSlide> decorator) {
        toInsert.add(new InsertOp(anchor, template, offset, decorator));
        return this;
    }

    public void apply() {
        for (InsertOp op : toInsert) {
            XSLFSlide copy = pptx.createSlide();
            copy.importContent(op.template);
            int anchorIndex = op.anchor.getSlideNumber() - 1;
            pptx.setSlideOrder(copy, anchorIndex + 1 + op.offset);
            if (op.decorator != null) {
                op.decorator.accept(copy);
            }
        }
        List<XSLFSlide> sortedRemovals = new ArrayList<>(toRemove);
        sortedRemovals.sort(Comparator.comparingInt(XSLFSlide::getSlideNumber).reversed());
        for (XSLFSlide slide : sortedRemovals) {
            pptx.removeSlide(slide.getSlideNumber() - 1);
        }
        toRemove.clear();
        toInsert.clear();
    }
}
