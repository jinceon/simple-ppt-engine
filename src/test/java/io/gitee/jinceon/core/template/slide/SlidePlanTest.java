package io.gitee.jinceon.core.template.slide;

import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFAutoShape;
import org.apache.poi.xslf.usermodel.XSLFSlide;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

class SlidePlanTest {

    @Test
    void insertsCopiesBeforeRemovingTemplates() throws IOException {
        XMLSlideShow ppt = new XMLSlideShow();
        XSLFSlide first = textSlide(ppt, "A");
        XSLFSlide template = textSlide(ppt, "B");
        XSLFSlide last = textSlide(ppt, "C");

        AtomicInteger decorated = new AtomicInteger();
        SlidePlan plan = new SlidePlan(ppt);
        plan.insertCopyAfter(first, template, 0, s -> decorated.incrementAndGet());
        plan.insertCopyAfter(first, template, 1, s -> decorated.incrementAndGet());
        plan.remove(template);
        plan.remove(last);
        plan.apply();

        Assertions.assertEquals(2, decorated.get());
        Assertions.assertEquals(List.of("A", "B", "B"), texts(ppt));
        ppt.close();
    }

    private static XSLFSlide textSlide(XMLSlideShow ppt, String text) {
        XSLFSlide slide = ppt.createSlide();
        XSLFAutoShape shape = slide.createAutoShape();
        shape.setText(text);
        return slide;
    }

    private static List<String> texts(XMLSlideShow ppt) {
        List<String> texts = new ArrayList<>();
        for (XSLFSlide slide : ppt.getSlides()) {
            texts.add(((XSLFAutoShape) slide.getShapes().get(0)).getText());
        }
        return texts;
    }
}
