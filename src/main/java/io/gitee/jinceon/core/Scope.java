package io.gitee.jinceon.core;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/** 一次循环迭代 / 一页 / 一个形状的局部变量集合 */
public class Scope {
    private final Map<String, Object> variables;

    public Scope(Map<String, Object> variables) {
        this.variables = Collections.unmodifiableMap(new HashMap<>(variables));
    }

    public static Scope of(Map<String, Object> variables) {
        return new Scope(variables);
    }

    public Map<String, Object> getVariables() {
        return variables;
    }
}
