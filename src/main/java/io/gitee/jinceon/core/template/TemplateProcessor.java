package io.gitee.jinceon.core.template;

import io.gitee.jinceon.core.DataSource;
import io.gitee.jinceon.core.Processor;
import io.gitee.jinceon.core.RenderContext;

public interface TemplateProcessor extends Processor {
    boolean supports(String directive);

    Object parseDirective(String expression, DataSource dataSource);

    default Object parseDirective(String expression, RenderContext ctx) {
        return parseDirective(expression, ctx.getDataSource());
    }

}
