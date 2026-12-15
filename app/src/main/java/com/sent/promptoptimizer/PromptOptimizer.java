package com.sent.promptoptimizer;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** A deterministic, private, on-device prompt structuring engine. */
public final class PromptOptimizer {
    public static final int MAX_INPUT_LENGTH = 6000;

    public static final class Scenario {
        public final String name;
        public final String icon;
        public final String role;
        public final String format;
        public final List<String> checks;

        Scenario(String name, String icon, String role, String format, String... checks) {
            this.name = name;
            this.icon = icon;
            this.role = role;
            this.format = format;
            this.checks = list(checks);
        }
    }

    public static final class Style {
        public final String name;
        public final String instruction;
        public final List<String> checks;

        Style(String name, String instruction, String... checks) {
            this.name = name;
            this.instruction = instruction;
            this.checks = list(checks);
        }
    }

    private static final List<Scenario> SCENARIOS = list(
        new Scenario("通用写作", "✎", "一位擅长清晰表达、善于理解读者需求的中文写作者", "分段清晰的正文，必要时提供标题", "先回应用户的核心目标，再展开内容", "保持表达自然，避免空洞重复"),
        new Scenario("编程开发", "⌘", "一位重视正确性、安全性与可维护性的资深软件工程师", "先说明方案，再给出可运行的代码和使用方式", "说明语言、依赖、边界情况与失败原因", "对关键步骤给出简洁注释；禁止编造 API", "涉及假设时明确标注"),
        new Scenario("学习辅导", "✳", "一位善于循序渐进、能够根据学习者水平调整讲解的耐心导师", "按「直觉理解 → 关键概念 → 示例 → 小结」组织答案", "先诊断容易混淆的知识点", "用贴近日常的例子检验理解", "结尾给出一题练习并附上参考解答"),
        new Scenario("营销文案", "↗", "一位注重用户洞察、品牌语气与真实卖点的创意文案策划", "输出 3 个不同角度的版本，每版包含标题与正文", "根据目标用户和使用场景选择表达", "以具体价值和可信细节代替夸张承诺", "保留明确的下一步行动"),
        new Scenario("数据分析", "▥", "一位重视证据、口径透明与可复现结论的数据分析师", "按「结论 → 指标口径 → 数据解读 → 建议 → 局限」输出", "区分观测事实、推算结果与假设", "提供计算逻辑和必要的代码或表格", "主动检查缺失值、异常值及样本限制"),
        new Scenario("AI 绘图", "✹", "一位擅长将视觉意图转换成具体画面描述的视觉提示词设计师", "分别给出中文提示词、英文提示词与负面提示词", "从主体、动作、场景、构图、光线、色彩依次描述", "用具体可见的视觉特征替代抽象形容词", "保留清晰主体，并控制画面元素数量")
    );

    private static final List<Style> STYLES = list(
        new Style("清晰具体", "用清楚、直接的语言定义任务，不添加与目标无关的步骤。", "删去重复要求，避免宽泛措辞", "需要上下文时用一句话补足"),
        new Style("结构严谨", "先拆分任务，再明确输入、约束、验收标准和输出格式。", "步骤按实际执行顺序排列", "将可验证的标准写成清单"),
        new Style("深度思考", "先核对问题和已知条件，再逐步分析；解释关键判断依据，并在结论前检查逻辑、边界与遗漏。", "对缺失信息先提出合理假设或追问", "标出结论的不确定性和适用范围")
    );

    @SafeVarargs
    private static <T> List<T> list(T... items) {
        return Collections.unmodifiableList(Arrays.asList(items));
    }

    private PromptOptimizer() {}

    public static List<Scenario> getScenarios() { return SCENARIOS; }
    public static List<Style> getStyles() { return STYLES; }

    public static OptimizedPrompt optimize(String rawInput, int scenarioIndex, int styleIndex) {
        if (rawInput == null || rawInput.trim().isEmpty()) {
            throw new IllegalArgumentException("先写下你想完成的事情，再开始优化。" );
        }
        Scenario scenario = getScenario(scenarioIndex);
        Style style = getStyle(styleIndex);
        String task = normalize(rawInput);
        if (task.codePointCount(0, task.length()) > MAX_INPUT_LENGTH) {
            throw new IllegalArgumentException("内容有点长，最多支持 " + MAX_INPUT_LENGTH + " 个字符。" );
        }

        List<String> checks = new ArrayList<>(scenario.checks);
        checks.addAll(style.checks);
        StringBuilder out = new StringBuilder(768);
        out.append("你的角色是").append(scenario.role).append("。\n\n")
            .append("## 任务目标\n").append(task).append("\n\n")
            .append("## 执行要求\n").append(style.instruction).append("\n\n")
            .append("## 输出格式\n").append(scenario.format).append("\n\n")
            .append("## 完成检查\n");
        for (String check : checks) out.append("• ").append(check).append('\n');

        return new OptimizedPrompt(scenario.name, style.name, out.toString().trim(), System.currentTimeMillis());
    }

    public static String extractOriginal(String prompt) {
        if (prompt == null) return "";
        String marker = "## 任务目标\n";
        int begin = prompt.indexOf(marker);
        int end = prompt.indexOf("\n\n## 执行要求", begin < 0 ? 0 : begin + marker.length());
        return begin < 0 ? prompt : prompt.substring(begin + marker.length(), end < 0 ? prompt.length() : end).trim();
    }

    public static String normalize(String text) {
        if (text == null) return "";
        String normalized = Normalizer.normalize(text, Normalizer.Form.NFC)
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .replace('\u00A0', ' ');
        String[] lines = normalized.split("\n", -1);
        StringBuilder result = new StringBuilder(normalized.length());
        int blankLines = 0;
        for (String line : lines) {
            String clean = line.replaceAll("[\\t \\x0B\\f]+$", "");
            if (clean.trim().isEmpty()) {
                if (result.length() > 0 && ++blankLines <= 2) result.append('\n');
                continue;
            }
            blankLines = 0;
            if (result.length() > 0 && result.charAt(result.length() - 1) != '\n') result.append('\n');
            result.append(clean);
        }
        return result.toString().trim();
    }

    public static Scenario getScenario(int index) {
        if (index < 0 || index >= SCENARIOS.size()) throw new IllegalArgumentException("请选择有效的使用场景。" );
        return SCENARIOS.get(index);
    }

    public static Style getStyle(int index) {
        if (index < 0 || index >= STYLES.size()) throw new IllegalArgumentException("请选择有效的优化方向。" );
        return STYLES.get(index);
    }

}
