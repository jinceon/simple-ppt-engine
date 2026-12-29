package io.gitee.jinceon.core.template.slide;

import io.gitee.jinceon.core.DataSource;
import io.gitee.jinceon.core.SimpleEngine;
import io.gitee.jinceon.core.TestFiles;
import org.apache.poi.xslf.usermodel.ShapeHelper;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFAutoShape;
import org.apache.poi.xslf.usermodel.XSLFShape;
import org.apache.poi.xslf.usermodel.XSLFSlide;
import org.apache.poi.xslf.usermodel.XSLFTextShape;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.awt.geom.Rectangle2D;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

class SlideDirectivePipelineTest {

    @Test
    void forAndIfOnSamePageUsePerPageScope() throws IOException {
        XMLSlideShow template = new XMLSlideShow(
                Files.newInputStream(Paths.get("src/test/resources/for-slide.pptx")));
        for (int i = template.getSlides().size() - 1; i >= 1; i--) {
            template.removeSlide(i);
        }
        XSLFSlide slide = template.getSlides().get(0);
        slide.clear();
        XSLFAutoShape shape = slide.createAutoShape();
        shape.setAnchor(new Rectangle2D.Double(0, 0, 100, 100));
        ShapeHelper.setAlternativeText(shape, "");
        shape.setText("#{ #_item_.name }(#{ #_index_ })");

        boolean noteSet = false;
        for (XSLFShape noteShape : slide.getNotes()) {
            if (noteShape instanceof XSLFTextShape textShape && textShape.getText().contains("#for")) {
                textShape.setText("#for = #users\n#if = #_item_.active");
                noteSet = true;
                break;
            }
        }
        Assertions.assertTrue(noteSet, "应找到模板中的备注文本框");

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        template.write(bytes);
        template.close();

        DataSource dataSource = new DataSource();
        dataSource.setVariable("users", List.of(
                new User("zhangsan", true),
                new User("lisi", false),
                new User("wangwu", true)
        ));
        SimpleEngine engine = new SimpleEngine(new ByteArrayInputStream(bytes.toByteArray()));
        engine.setDataSource(dataSource);
        engine.process();

        String outputFile = TestFiles.output("test-pipeline.pptx");
        engine.save(outputFile);
        XMLSlideShow output = new XMLSlideShow(Files.newInputStream(Paths.get(outputFile)));
        List<String> texts = new ArrayList<>();
        for (XSLFSlide outSlide : output.getSlides()) {
            texts.add(((XSLFAutoShape) outSlide.getShapes().get(0)).getText());
        }
        Assertions.assertEquals(List.of("zhangsan(0)", "wangwu(2)"), texts);
        output.close();
    }

    public static class User {
        private final String name;
        private final boolean active;

        public User(String name, boolean active) {
            this.name = name;
            this.active = active;
        }

        public String getName() {
            return name;
        }

        public boolean isActive() {
            return active;
        }
    }
}
