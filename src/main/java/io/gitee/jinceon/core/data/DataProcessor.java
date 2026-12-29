package io.gitee.jinceon.core.data;

import io.gitee.jinceon.core.DataSource;
import io.gitee.jinceon.core.Processor;
import io.gitee.jinceon.core.RenderContext;
import org.apache.poi.xslf.usermodel.XSLFShape;

public interface DataProcessor extends Processor {
    boolean supports(XSLFShape shape);
    void process(XSLFShape shape, DataSource dataSource);

    /** supports 保持静态能力声明；执行阶段按当前作用域求值 */
    default void process(XSLFShape shape, RenderContext ctx) {
        process(shape, ctx.getDataSource());
    }
}
