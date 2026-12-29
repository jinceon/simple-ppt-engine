package io.gitee.jinceon.core.template;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.List;

class DirectiveParserTest {

    @Test
    void parsesMultipleDirectivesAndIgnoresPlainText() {
        String notes = "模板说明：候选人介绍\n#for = #users\n#slot = aaa\n普通备注 = 不是指令\n#if=#users.size()>0";
        List<Directive> directives = DirectiveParser.parseAll(notes, "slide-1");

        Assertions.assertEquals(3, directives.size());
        Assertions.assertEquals("#for", directives.get(0).name());
        Assertions.assertEquals(" #users", directives.get(0).expression());
        Assertions.assertEquals("#slot", directives.get(1).name());
        Assertions.assertEquals(" aaa", directives.get(1).expression());
        Assertions.assertEquals("#if", directives.get(2).name());
        Assertions.assertEquals("#users.size()>0", directives.get(2).expression());
        Assertions.assertEquals("slide-1", directives.get(0).source());
    }

    @Test
    void isDirectiveLineMatchesLegacyRule() {
        Assertions.assertTrue(DirectiveParser.isDirectiveLine("#if = true"));
        Assertions.assertTrue(DirectiveParser.isDirectiveLine("#for=#users"));
        Assertions.assertTrue(DirectiveParser.isDirectiveLine("  #slot=aaa  "));
        Assertions.assertFalse(DirectiveParser.isDirectiveLine("#=1"));
        Assertions.assertFalse(DirectiveParser.isDirectiveLine("普通说明 = 内容"));
        Assertions.assertFalse(DirectiveParser.isDirectiveLine(null));
    }
}
