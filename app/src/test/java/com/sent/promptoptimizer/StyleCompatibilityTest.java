package com.sent.promptoptimizer;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public final class StyleCompatibilityTest {
    @Test public void mapsPreviousStyleNamesToTheThreeFocusedDirections() {
        assertStyle("清晰具体", "清晰具体");
        assertStyle("清晰精炼", "清晰具体");
        assertStyle("结构严谨", "结构严谨");
        assertStyle("拆解步骤", "结构严谨");
        for (String taskFirstStyle : new String[] {"创意发散", "专业严谨"}) {
            assertStyle(taskFirstStyle, "清晰具体");
        }
        for (String structuredStyle : new String[] {"拆解步骤", "执行落地", "教学讲解"}) {
            assertStyle(structuredStyle, "结构严谨");
        }
        for (String decisionStyle : new String[] {"深度思考", "批判审查", "方案比较"}) {
            assertStyle(decisionStyle, "分析决策");
        }
    }

    @Test public void preservesCurrentDirectionNames() {
        for (int i = 0; i < PromptOptimizer.getStyles().size(); i++) {
            PromptOptimizer.Style style = PromptOptimizer.getStyle(i);
            assertEquals(i, PromptOptimizer.styleIndexForName(style.name));
        }
    }

    private static void assertStyle(String legacyName, String currentName) {
        assertEquals(currentName, PromptOptimizer.getStyle(PromptOptimizer.styleIndexForName(legacyName)).name);
    }
}
