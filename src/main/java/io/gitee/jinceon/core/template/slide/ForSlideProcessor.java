package io.gitee.jinceon.core.template.slide;

import io.gitee.jinceon.core.DataSource;
import io.gitee.jinceon.core.Order;
import io.gitee.jinceon.core.RenderContext;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.sl.usermodel.Shape;
import org.apache.poi.sl.usermodel.Slide;
import org.apache.poi.sl.usermodel.SlideShow;
import org.apache.poi.xslf.usermodel.*;
import org.springframework.util.StringUtils;

import java.util.List;

/**
 * #for = items
 * when `items` is null or empty array (list), slide will be removed
 */
@Order(1900)
@Slf4j
public class ForSlideProcessor implements SlideProcessor {
    private static final String DIRECTIVE = "#for";
    private static final String INDEX_PLACEHOLDER = "#_index_";

    @Override
    public boolean supports(String directive) {
        return directive.equals(DIRECTIVE);
    }

    @Override
    public Object parseDirective(String expression, DataSource dataSource) {
        return parseDirective(expression, RenderContext.of(dataSource));
    }

    @Override
    public Object parseDirective(String expression, RenderContext ctx) {
        Object o = ctx.eval(expression);
        log.debug("expression:{}, value:{}", expression, o);
        return o;
    }

    /**
     * 将 slide 里所有shape的 #users[#_index_] 替换成 #users[0] #user[1]等下标
     */
    @Override
    public void process(XSLFSlide slide, Object context) {
        SlideShow ppt = slide.getSlideShow();
        if(!(ppt instanceof XMLSlideShow pptx)){
            throw new UnsupportedOperationException("only supports pptx");
        }

        int size = 0;
        if(context instanceof List<?> list){
            size = list.size();
        }else if(context instanceof Object[] array){
            size = array.length;
        }
        if(size == 0){
            log.debug("#for=null or empty, delete slide");
            new SlidePlan(pptx).remove(slide).apply();
            return;
        }
        log.debug("#for=[ {} item{} ], insert {} clone slide{}", size, size>1?"s":"", size-1, size>2?"s":"");
        SlidePlan plan = new SlidePlan(pptx);
        for (int page = 1; page < size; page++) {
            // 自身占了一张幻灯片，只需复制 size-1 张
            int index = page;
            plan.insertCopyAfter(slide, slide, page - 1, cloned -> replaceIndex(cloned, index + ""));
        }
        plan.apply();
        replaceIndex(slide, "0");//自身的下标也要换，并且要最后，不然复制的就不是#_index_，就没法替换下标了
    }

    static void replaceIndex(Slide slide, String pageIndex){
        List<Shape> shapes = slide.getShapes();
        for (Shape shape : shapes) {
            if (shape instanceof XSLFAutoShape) {
                XSLFAutoShape xslfAutoShape = (XSLFAutoShape) shape;
                String text = xslfAutoShape.getText();
                if (StringUtils.hasText(text) && text.contains(INDEX_PLACEHOLDER)) {
                    List<XSLFTextParagraph> textParagraphs = xslfAutoShape.getTextParagraphs();
                    for (XSLFTextParagraph textParagraph : textParagraphs) {
                        List<XSLFTextRun> textRuns = textParagraph.getTextRuns();
                        for (XSLFTextRun textRun : textRuns) {
                            String rawText = textRun.getRawText();
                            if (StringUtils.hasText(rawText) && rawText.contains(INDEX_PLACEHOLDER)) {
                                textRun.setText(StringUtils.replace(rawText, INDEX_PLACEHOLDER, pageIndex));
                            }
                        }
                    }
                }
            } else if (shape instanceof XSLFShape){
                XSLFShape shape1 = (XSLFShape) shape;
                ShapeHelper.setAlternativeText(shape1,
                        StringUtils.replace(ShapeHelper.getAlternativeText(shape1), INDEX_PLACEHOLDER, pageIndex));
            }
        }
    }
}
