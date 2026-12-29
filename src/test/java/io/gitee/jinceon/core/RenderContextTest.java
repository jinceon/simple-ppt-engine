package io.gitee.jinceon.core;

import io.gitee.jinceon.core.data.TextDataProcessor;
import org.apache.poi.xslf.usermodel.ShapeHelper;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFAutoShape;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Map;

class RenderContextTest {

    @Test
    void childScopeReadsParentAndOverridesWithoutPollutingRoot() {
        DataSource dataSource = new DataSource();
        dataSource.setVariable("name", "global");
        dataSource.setVariable("count", 10);

        RenderContext root = RenderContext.of(dataSource);
        RenderContext child = root.child(Scope.of(Map.of(
                "_index_", 2,
                "_item_", Map.of("name", "zhangsan"),
                "name", "local"
        )));

        Assertions.assertEquals("global", root.eval("#name"));
        Assertions.assertEquals("local", child.eval("#name"));
        Assertions.assertEquals(10, child.eval("#count"));
        Assertions.assertEquals(2, child.eval("#_index_"));
        Assertions.assertEquals("zhangsan", child.eval("#_item_['name']"));
        Assertions.assertNull(root.eval("#_index_"), "子作用域变量不应污染根上下文");
    }

    @Test
    void nestedScopesResolveToInnermost() {
        DataSource dataSource = new DataSource();
        RenderContext root = RenderContext.of(dataSource);
        RenderContext outer = root.child(Scope.of(Map.of("_index_", 0, "tag", "outer")));
        RenderContext inner = outer.child(Scope.of(Map.of("_index_", 5)));

        Assertions.assertEquals(5, inner.eval("#_index_"));
        Assertions.assertEquals("outer", inner.eval("#tag"));
        Assertions.assertEquals(0, outer.eval("#_index_"));
    }

    @Test
    void migratedDataProcessorEvaluatesInCurrentScope() throws IOException {
        XMLSlideShow ppt = new XMLSlideShow();
        XSLFAutoShape shape = ppt.createSlide().createAutoShape();
        ShapeHelper.setAlternativeText(shape, "");
        shape.setText("Hello, #{ #_item_['name'] } (#{ #_index_ })");

        DataSource dataSource = new DataSource();
        RenderContext ctx = RenderContext.of(dataSource).child(Scope.of(Map.of(
                "_index_", 3,
                "_item_", Map.of("name", "lisi")
        )));

        new TextDataProcessor().process(shape, ctx);
        Assertions.assertEquals("Hello, lisi (3)", shape.getText());
        ppt.close();
    }
}
