package io.gitee.jinceon.core;

import org.springframework.expression.EvaluationContext;
import org.springframework.expression.spel.support.StandardEvaluationContext;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

public class DataSource {
    private final StandardEvaluationContext evaluationContext = new StandardEvaluationContext();
    private final Map<String, Object> variables = new HashMap<>();

    public void setVariable(String name, Object value){
        this.evaluationContext.setVariable(name, value);
        this.variables.put(name, value);
    }

    public Map<String, Object> getVariables(){
        return Collections.unmodifiableMap(this.variables);
    }

    public EvaluationContext getEvaluationContext(){
        return this.evaluationContext;
    }
}
