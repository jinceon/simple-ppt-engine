package io.gitee.jinceon.core.template;

import lombok.extern.slf4j.Slf4j;
import org.apache.poi.xslf.usermodel.XSLFNotes;
import org.apache.poi.xslf.usermodel.XSLFShape;
import org.apache.poi.xslf.usermodel.XSLFSlide;
import org.apache.poi.xslf.usermodel.XSLFTextParagraph;
import org.apache.poi.xslf.usermodel.XSLFTextShape;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;

/** 解析备注 / 可选文字中的指令行，忽略非指令说明文字 */
@Slf4j
public final class DirectiveParser {
    private DirectiveParser() {}

    /**
     * 与原有解析规则一致：等号前至少要有 # 号加一个字符（即 '=' 下标 > 2）。
     * 例如 "#if = true"、"#for=#users" 有效；"#=1"、普通说明文字无效。
     */
    public static boolean isDirectiveLine(String line) {
        if (line == null) {
            return false;
        }
        int spliter = line.indexOf("=");
        if (spliter <= 2) {
            return false;
        }
        String name = StringUtils.trimAllWhitespace(line.substring(0, spliter));
        return name.startsWith("#") && name.length() > 1;
    }

    public static List<Directive> parseAll(String text, Object source) {
        List<Directive> directives = new ArrayList<>();
        if (!StringUtils.hasText(text)) {
            return directives;
        }
        for (String line : text.split("\\r?\\n")) {
            String trimmed = line.trim();
            if (isDirectiveLine(trimmed)) {
                directives.add(Directive.parse(trimmed, source));
            }
        }
        return directives;
    }

    /** 读取幻灯片备注中的全部指令（支持多行） */
    public static List<Directive> getDirectivesFromNotes(XSLFSlide slide) {
        XSLFNotes notes = slide.getNotes();
        if (notes == null) {
            return List.of();
        }
        List<Directive> directives = new ArrayList<>();
        for (XSLFShape shape : notes) {
            if (shape instanceof XSLFTextShape txShape) {
                for (XSLFTextParagraph paragraph : txShape.getTextParagraphs()) {
                    String text = paragraph.getText();
                    log.debug("get notes {}", text);
                    directives.addAll(parseAll(text, slide));
                }
            }
        }
        return directives;
    }
}
