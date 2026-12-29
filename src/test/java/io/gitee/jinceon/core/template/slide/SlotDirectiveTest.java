package io.gitee.jinceon.core.template.slide;

import io.gitee.jinceon.core.DataSource;
import io.gitee.jinceon.core.SimpleEngine;
import io.gitee.jinceon.core.TestFiles;
import org.apache.poi.xslf.usermodel.ShapeHelper;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFAutoShape;
import org.apache.poi.xslf.usermodel.XSLFNotes;
import org.apache.poi.xslf.usermodel.XSLFSlide;
import org.apache.poi.xslf.usermodel.XSLFTextBox;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.awt.geom.Rectangle2D;
import java.lang.reflect.Method;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

class SlotDirectiveTest {

    @Test
    void selectsTemplatePerDataItemInDataOrder() throws IOException {
        XMLSlideShow template = blankTemplate();
        page(template, "#slot = A", "A: #{ #_item_.name }");
        page(template, "#slot = B", "B: #{ #_item_.name }");
        page(template, "#slot = C", "C: #{ #_item_.name }");
        page(template, "#for = #candidates | slot = #_item_.template", "");

        String[] types = "ABAACBCACB".split("");
        List<Candidate> candidates = new ArrayList<>();
        for (int i = 0; i < types.length; i++) {
            candidates.add(new Candidate("c" + i, types[i]));
        }
        DataSource dataSource = new DataSource();
        dataSource.setVariable("candidates", candidates);

        List<String> texts = renderTexts(template, dataSource, "test-slot.pptx");
        Assertions.assertEquals(List.of(
                "A: c0", "B: c1", "A: c2", "A: c3", "C: c4",
                "B: c5", "C: c6", "A: c7", "C: c8", "B: c9"), texts);
    }

    @Test
    void fallsBackToDefaultSlot() throws IOException {
        XMLSlideShow template = blankTemplate();
        page(template, "#slot = A", "A: #{ #_item_.name }");
        page(template, "#slot = _default", "DEFAULT: #{ #_item_.name }");
        page(template, "#for = #candidates | slot = #_item_.template", "");

        DataSource dataSource = new DataSource();
        dataSource.setVariable("candidates", List.of(
                new Candidate("c0", "A"),
                new Candidate("c1", "Z")));

        List<String> texts = renderTexts(template, dataSource, "test-slot-default.pptx");
        Assertions.assertEquals(List.of("A: c0", "DEFAULT: c1"), texts);
    }

    @Test
    void throwsWhenSlotNotFound() throws IOException {
        XMLSlideShow template = blankTemplate();
        page(template, "#slot = A", "A");
        page(template, "#for = #candidates | slot = #_item_.template", "");

        DataSource dataSource = new DataSource();
        dataSource.setVariable("candidates", List.of(new Candidate("c0", "B")));

        Exception ex = Assertions.assertThrows(IllegalArgumentException.class,
                () -> renderTexts(template, dataSource, "test-slot-miss.pptx"));
        Assertions.assertTrue(ex.getMessage().contains("#slot=B"), ex.getMessage());
    }

    private static List<String> renderTexts(XMLSlideShow template, DataSource dataSource, String outputName)
            throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        template.write(bytes);
        template.close();

        SimpleEngine engine = new SimpleEngine(new ByteArrayInputStream(bytes.toByteArray()));
        engine.setDataSource(dataSource);
        engine.process();
        String outputFile = TestFiles.output(outputName);
        engine.save(outputFile);

        XMLSlideShow output = new XMLSlideShow(Files.newInputStream(Paths.get(outputFile)));
        List<String> texts = new ArrayList<>();
        for (XSLFSlide slide : output.getSlides()) {
            texts.add(((XSLFAutoShape) slide.getShapes().get(0)).getText());
        }
        output.close();
        return texts;
    }

    private static XMLSlideShow blankTemplate() throws IOException {
        XMLSlideShow ppt = new XMLSlideShow(
                Files.newInputStream(Paths.get("src/test/resources/for-slide.pptx")));
        while (ppt.getSlides().size() > 0) {
            ppt.removeSlide(0);
        }
        return ppt;
    }

    private static XSLFSlide page(XMLSlideShow ppt, String notesText, String bodyText) {
        XSLFSlide slide = ppt.createSlide();
        XSLFAutoShape shape = slide.createAutoShape();
        shape.setAnchor(new Rectangle2D.Double(0, 0, 100, 100));
        ShapeHelper.setAlternativeText(shape, "");
        shape.setText(bodyText);

        XSLFNotes notes = createNotes(ppt, slide);
        XSLFTextBox box = notes.createTextBox();
        box.setAnchor(new Rectangle2D.Double(0, 0, 100, 100));
        box.setText(notesText);
        return slide;
    }

    /** POI 未公开为新 slide 创建备注页的 API，测试辅助通过反射调用 */
    private static XSLFNotes createNotes(XMLSlideShow ppt, XSLFSlide slide) {
        try {
            Method method = XMLSlideShow.class.getDeclaredMethod("createNotesSlide", XSLFSlide.class);
            method.setAccessible(true);
            return (XSLFNotes) method.invoke(ppt, slide);
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
    }

    public static class Candidate {
        private final String name;
        private final String template;

        public Candidate(String name, String template) {
            this.name = name;
            this.template = template;
        }

        public String getName() {
            return name;
        }

        public String getTemplate() {
            return template;
        }
    }
}
