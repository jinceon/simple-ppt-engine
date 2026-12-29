package io.gitee.jinceon.core;

import org.springframework.expression.EvaluationContext;
import org.springframework.expression.common.TemplateParserContext;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.expression.spel.support.StandardEvaluationContext;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.Map;

/**
 * 渲染上下文：根 DataSource + 作用域栈。
 * 每个展开页 / 每个形状可持有自己的子上下文；子作用域变量覆盖外层与全局变量，
 * 且不会污染全局 DataSource。
 */
public class RenderContext {
    private static final SpelExpressionParser PARSER = new SpelExpressionParser();

    private final DataSource dataSource;
    private final Deque<Map<String, Object>> scopes;
    private final EvaluationContext evaluationContext;

    private RenderContext(DataSource dataSource, Deque<Map<String, Object>> scopes,
                          EvaluationContext evaluationContext) {
        this.dataSource = dataSource;
        this.scopes = scopes;
        this.evaluationContext = evaluationContext;
    }

    public static RenderContext of(DataSource dataSource) {
        return new RenderContext(dataSource, new ArrayDeque<>(), dataSource.getEvaluationContext());
    }

    /** 创建绑定了指定变量的子作用域；原 RenderContext 不变 */
    public RenderContext child(Scope scope) {
        StandardEvaluationContext child = new StandardEvaluationContext();
        dataSource.getVariables().forEach(child::setVariable);
        // 从栈底到栈顶依次叠加，保证内层作用域覆盖外层
        Iterator<Map<String, Object>> fromOuter = scopes.descendingIterator();
        while (fromOuter.hasNext()) {
            fromOuter.next().forEach(child::setVariable);
        }
        scope.getVariables().forEach(child::setVariable);

        Deque<Map<String, Object>> next = new ArrayDeque<>(scopes);
        next.push(scope.getVariables());
        return new RenderContext(dataSource, next, child);
    }

    public EvaluationContext getEvaluationContext() {
        return evaluationContext;
    }

    public Object eval(String spel) {
        return PARSER.parseExpression(spel).getValue(getEvaluationContext());
    }

    public Object evalTemplate(String template) {
        return evalTemplate(template, null);
    }

    public Object evalTemplate(String template, Object rootObject) {
        return PARSER.parseExpression(template, new TemplateParserContext())
                .getValue(getEvaluationContext(), rootObject);
    }

    public DataSource getDataSource() {
        return dataSource;
    }
}
