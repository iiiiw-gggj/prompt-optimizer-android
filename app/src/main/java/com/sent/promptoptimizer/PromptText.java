package com.sent.promptoptimizer;

/** Unicode code-point limits shared by the editor UI and prompt validation. */
public final class PromptText {
    private PromptText() {}

    public static int codePointCount(CharSequence value) {
        if (value == null) return 0;
        return Character.codePointCount(value, 0, value.length());
    }

    /**
     * Returns null when the replacement fits, otherwise a prefix that fits without splitting
     * a surrogate pair. destinationStart/destinationEnd describe the replaced range.
     */
    public static CharSequence filterToCodePointLimit(CharSequence source, int sourceStart, int sourceEnd,
                                                       CharSequence destination, int destinationStart,
                                                       int destinationEnd, int maximum) {
        int destinationLength = codePointCount(destination);
        int replacedLength = Character.codePointCount(destination, destinationStart, destinationEnd);
        int available = Math.max(0, maximum - (destinationLength - replacedLength));
        int sourceLength = Character.codePointCount(source, sourceStart, sourceEnd);
        if (sourceLength <= available) return null;
        CharSequence accepted = source.subSequence(sourceStart, sourceEnd);
        int safeEnd = Character.offsetByCodePoints(accepted, 0, available);
        return accepted.subSequence(0, safeEnd);
    }
}
