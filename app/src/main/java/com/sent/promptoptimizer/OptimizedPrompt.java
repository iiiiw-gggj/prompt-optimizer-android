package com.sent.promptoptimizer;

/** A ready-to-copy prompt and its display metadata. */
public final class OptimizedPrompt {
    private final String scenario;
    private final String style;
    private final String content;
    private final long createdAt;
    private final String originalInput;

    public OptimizedPrompt(String scenario, String style, String content, long createdAt) {
        this(scenario, style, content, createdAt, PromptOptimizer.extractOriginal(content));
    }

    public OptimizedPrompt(String scenario, String style, String content, long createdAt, String originalInput) {
        this.scenario = scenario;
        this.style = style;
        this.content = content;
        this.createdAt = createdAt;
        this.originalInput = originalInput == null ? "" : originalInput;
    }

    public String getScenario() {
        return scenario;
    }

    public String getStyle() {
        return style;
    }

    public String getContent() {
        return content;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public String getOriginalInput() {
        return originalInput;
    }

    public String getPreview() {
        String compact = content.replace('\n', ' ').replaceAll("\\s+", " ").trim();
        if (compact.length() <= 82) return compact;
        return compact.substring(0, 79).trim() + "…";
    }
}
