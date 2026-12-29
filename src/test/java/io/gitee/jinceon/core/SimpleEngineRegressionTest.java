package io.gitee.jinceon.core;

import io.gitee.jinceon.core.data.DataProcessor;
import org.apache.poi.xslf.usermodel.ShapeHelper;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFAutoShape;
import org.apache.poi.xslf.usermodel.XSLFGroupShape;
import org.apache.poi.xslf.usermodel.XSLFShape;
import org.apache.poi.xslf.usermodel.XSLFSlide;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.awt.geom.Rectangle2D;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** P0 行为保持回归测试：以断言锁定现有渲染行为，作为架构演进的安全网 */
class SimpleEngineRegressionTest {

    @Test
    void forSlideExpandsPagesInDataOrder() throws IOException {
        DataSource dataSource = new DataSource();
        dataSource.setVariable("users1", null);
        dataSource.setVariable("users2", new ArrayList<>());
        List<Object> pages = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            pages.add(java.util.Map.of("page", i + 1));
        }
        dataSource.setVariable("pages", pages.toArray());

        SimpleEngine engine = new SimpleEngine("src/test/resources/for-slide.pptx");
        engine.setDataSource(dataSource);
        engine.process();

        XMLSlideShow output = render(engine);
        // 3 页来自 #for=#pages，另 1 页是模板中无指令的普通页
        Assertions.assertEquals(4, output.getSlides().size());
        List<String> texts = new ArrayList<>();
        for (XSLFSlide slide : output.getSlides()) {
            StringBuilder sb = new StringBuilder();
            for (XSLFShape shape : slide.getShapes()) {
                if (shape instanceof XSLFAutoShape) {
                    sb.append(((XSLFAutoShape) shape).getText());
                }
            }
            texts.add(sb.toString().replaceAll("\\s+", ""));
        }
        Assertions.assertTrue(texts.get(0).contains("1页"), texts.toString());
        Assertions.assertTrue(texts.get(1).contains("2页"), texts.toString());
        Assertions.assertTrue(texts.get(2).contains("3页"), texts.toString());
    }

    @Test
    void ifSlideFiltersPages() throws IOException {
        DataSource dataSource = new DataSource();
        dataSource.setVariable("users", List.of(new Named("jinceon")));
        dataSource.setVariable("users1", null);
        dataSource.setVariable("users2", new ArrayList<>());

        SimpleEngine engine = new SimpleEngine("src/test/resources/if-slide.pptx");
        engine.setDataSource(dataSource);
        engine.process();

        XMLSlideShow output = render(engine);
        Assertions.assertEquals(1, output.getSlides().size());
        List<XSLFShape> shapes = output.getSlides().get(0).getShapes();
        Assertions.assertEquals("你好，jinceon", ((XSLFAutoShape) shapes.get(1)).getText());
    }

    @Test
    void ifShapeHidesShape() throws IOException {
        DataSource dataSource = new DataSource();
        dataSource.setVariable("name", "延春");

        SimpleEngine engine = new SimpleEngine("src/test/resources/if-shape.pptx");
        engine.setDataSource(dataSource);
        engine.process();

        XMLSlideShow output = render(engine);
        List<XSLFShape> shapes = output.getSlides().get(0).getShapes();
        Assertions.assertEquals(2, shapes.size());
        Assertions.assertEquals("name !=null     保留", ((XSLFAutoShape) shapes.get(1)).getText());
    }

    @Test
    void groupShapeChildrenAreHandledBySingleDataProcessor() throws IOException {
        XMLSlideShow template = new XMLSlideShow();
        XSLFSlide slide = template.createSlide();
        XSLFGroupShape group = slide.createGroup();
        group.setAnchor(new Rectangle2D.Double(0, 0, 200, 100));
        XSLFAutoShape first = group.createAutoShape();
        first.setAnchor(new Rectangle2D.Double(0, 0, 100, 100));
        ShapeHelper.setAlternativeText(first, "");
        first.setText("Hello, #{ #name }");
        XSLFAutoShape second = group.createAutoShape();
        second.setAnchor(new Rectangle2D.Double(100, 0, 100, 100));
        ShapeHelper.setAlternativeText(second, "");
        second.setText("Bye, #{ #name }");

        ByteArrayOutputStream templateBytes = new ByteArrayOutputStream();
        template.write(templateBytes);
        template.close();

        DataSource dataSource = new DataSource();
        dataSource.setVariable("name", "jinceon");
        CountingDataProcessor counter = new CountingDataProcessor();
        SimpleEngine engine = new SimpleEngine(new ByteArrayInputStream(templateBytes.toByteArray()));
        engine.addProcessor(counter);
        engine.setDataSource(dataSource);
        engine.process();

        XMLSlideShow output = render(engine);
        List<String> texts = new ArrayList<>();
        for (XSLFShape shape : output.getSlides().get(0).getShapes()) {
            XSLFGroupShape outGroup = (XSLFGroupShape) shape;
            for (XSLFShape child : outGroup.getShapes()) {
                texts.add(((XSLFAutoShape) child).getText());
            }
        }
        Assertions.assertEquals(List.of("Hello, jinceon", "Bye, jinceon"), texts);
        Assertions.assertEquals(0, counter.count, "组合形状内每个子元素应只被第一个支持的 DataProcessor 处理");
    }

    @Test
    void saveThrowsWhenOutputPathIsInvalid() throws IOException {
        XMLSlideShow template = new XMLSlideShow();
        template.createSlide();
        ByteArrayOutputStream templateBytes = new ByteArrayOutputStream();
        template.write(templateBytes);
        template.close();

        SimpleEngine engine = new SimpleEngine(new ByteArrayInputStream(templateBytes.toByteArray()));
        String invalidPath = TestFiles.output("missing-dir/should-fail.pptx");
        Assertions.assertThrows(RuntimeException.class, () -> engine.save(invalidPath));
    }

    private static XMLSlideShow render(SimpleEngine engine) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        engine.save(bos);
        return new XMLSlideShow(new ByteArrayInputStream(bos.toByteArray()));
    }

    @Order(200)
    static class CountingDataProcessor implements DataProcessor {
        int count = 0;

        @Override
        public boolean supports(XSLFShape shape) {
            return shape instanceof XSLFAutoShape;
        }

        @Override
        public void process(XSLFShape shape, DataSource dataSource) {
            count++;
        }
    }

    public static class Named {
        private final String name;

        public Named(String name) {
            this.name = name;
        }

        public String getName() {
            return name;
        }
    }
}
