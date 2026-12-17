package com.sent.promptoptimizer;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public final class PromptOptimizerTest {
    @Test
    public void generatesCompletePromptWithExpectedSections() {
        OptimizedPrompt result = PromptOptimizer.optimize("整理一周的饮食计划", 0, 0);

        assertEquals("通用写作", result.getScenario());
        assertEquals("清晰具体", result.getStyle());
        assertTrue(result.getContent().startsWith("你的角色是"));
        assertTrue(result.getContent().contains("## 任务目标\n整理一周的饮食计划"));
        assertTrue(result.getContent().contains("## 执行要求"));
        assertTrue(result.getContent().contains("## 输出格式"));
        assertTrue(result.getContent().contains("## 完成检查"));
        assertTrue(result.getCreatedAt() > 0);
    }

    @Test
    public void scenarioChangesRoleAndFormat() {
        OptimizedPrompt result = PromptOptimizer.optimize("检查这段代码", 1, 1);

        assertEquals("编程开发", result.getScenario());
        assertTrue(result.getContent().contains("资深软件工程师"));
        assertTrue(result.getContent().contains("可运行的代码"));
        assertTrue(result.getContent().contains("验收标准"));
    }

    @Test
    public void deepThinkingAddsReviewInstructions() {
        OptimizedPrompt result = PromptOptimizer.optimize("比较两种储蓄方式", 4, 2);

        assertEquals("数据分析", result.getScenario());
        assertEquals("深度思考", result.getStyle());
        assertTrue(result.getContent().contains("检查逻辑、边界与遗漏"));
        assertTrue(result.getContent().contains("不确定性"));
    }

    @Test
    public void retainsEmojiAndNormalizesWhitespace() {
        String raw = " 规划 📅 2026 \r\n\r\n\r\n   for (int i = 0; i < 3; i++) {\t \r\n\t    重点处理 \t\t并保留缩进\r\n   }  ";
        OptimizedPrompt result = PromptOptimizer.optimize(raw, 2, 0);

        assertTrue(result.getContent().contains(
            "规划 📅 2026\n\n   for (int i = 0; i < 3; i++) {\n\t    重点处理 \t\t并保留缩进\n   }"));
        assertFalse(result.getContent().contains("\r"));
    }

    @Test
    public void rejectsEmptyAndOverlongInput() {
        assertIllegalArgument(() -> PromptOptimizer.optimize(" \n\t ", 0, 0));
        assertIllegalArgument(() -> PromptOptimizer.optimize(
            "x".repeat(PromptOptimizer.MAX_INPUT_LENGTH + 1), 0, 0));
    }

    @Test
    public void appliesInputLimitByUnicodeCodePoint() {
        String exactEmojiLimit = "😀".repeat(PromptOptimizer.MAX_INPUT_LENGTH);
        assertEquals(PromptOptimizer.MAX_INPUT_LENGTH,
            PromptText.codePointCount(PromptOptimizer.normalize(exactEmojiLimit)));
        PromptOptimizer.optimize(exactEmojiLimit, 0, 0);
        assertIllegalArgument(() -> PromptOptimizer.optimize(exactEmojiLimit + "🔥", 0, 0));
    }

    @Test
    public void rejectsMissingOrInvalidScenarioAndStyle() {
        assertIllegalArgument(() -> PromptOptimizer.optimize(null, 0, 0));
        assertIllegalArgument(() -> PromptOptimizer.optimize("hello", 99, 0));
        assertIllegalArgument(() -> PromptOptimizer.optimize("hello", 0, -1));
    }

    @Test
    public void historyTrimKeepsNewestTwentyItems() {
        List<OptimizedPrompt> items = new ArrayList<>();
        for (int i = 0; i < HistoryRepository.MAX_RECORDS + 3; i++) {
            items.add(new OptimizedPrompt("通用写作", "清晰具体", "item-" + i, i));
        }
        HistoryRepository.trimToLimit(items);

        assertEquals(HistoryRepository.MAX_RECORDS, items.size());
        assertEquals("item-0", items.get(0).getContent());
        assertEquals("item-19", items.get(19).getContent());
    }

    @Test
    public void optimizedPromptPreviewIsCompactAndBounded() {
        OptimizedPrompt item = new OptimizedPrompt("通用写作", "清晰具体",
            "第一行\n第二行\n" + "x".repeat(100), 1L);
        assertTrue(item.getPreview().startsWith("第一行 第二行"));
        assertTrue(item.getPreview().length() <= 82);
    }

    @Test
    public void includesAllSixSpecializedScenarios() {
        assertEquals(6, PromptOptimizer.getScenarios().size());
        assertEquals(3, PromptOptimizer.getStyles().size());
        assertNotNull(PromptOptimizer.getScenario(5).role);
        assertEquals("AI 绘图", PromptOptimizer.getScenario(5).name);
    }

    private static void assertIllegalArgument(Runnable action) {
        try {
            action.run();
        } catch (IllegalArgumentException expected) {
            return;
        }
        throw new AssertionError("Expected IllegalArgumentException");
    }
}
