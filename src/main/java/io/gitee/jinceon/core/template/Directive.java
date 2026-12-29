package io.gitee.jinceon.core.template;

import org.springframework.util.StringUtils;

/** 一条解析后的模板指令：#name = expression */
public record Directive(String name, String expression, String rawLine, Object source) {

    public static Directive parse(String line, Object source) {
        int spliter = line.indexOf("=");
        String name = StringUtils.trimAllWhitespace(line.substring(0, spliter));
        String expression = line.substring(spliter + 1);
        return new Directive(name, expression, line, source);
    }
}
