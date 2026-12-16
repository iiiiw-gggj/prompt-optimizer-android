package com.sent.promptoptimizer;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public final class ApiConfigStoreTest {
    @Test public void serializesAndRestoresIndependentProfileSettings() {
        ApiProfile anthropic = new ApiProfile("claude-work", "工作 Claude", ApiProfile.PROVIDER_ANTHROPIC,
            "https://api.anthropic.com", "claude-sonnet-4-5", 0.4f, 180000, 12000,
            ApiProfile.THINKING_HIGH, ApiProfile.PROTOCOL_ANTHROPIC_MESSAGES);
        ApiProfile gemini = new ApiProfile("gemini-personal", "个人 Gemini", ApiProfile.PROVIDER_GEMINI,
            "https://generativelanguage.googleapis.com/v1beta", "gemini-2.5-flash", 0.8f, 96000, 8192,
            ApiProfile.THINKING_LOW, ApiProfile.PROTOCOL_GEMINI);

        List<ApiProfile> restored = ApiConfigStore.parseProfiles(
            ApiConfigStore.serializeProfiles(Arrays.asList(anthropic, gemini)));

        assertEquals(2, restored.size());
        assertProfileEquals(anthropic, restored.get(0));
        assertProfileEquals(gemini, restored.get(1));
        assertTrue("serialized configuration must not contain API key fields",
            !ApiConfigStore.serializeProfiles(Collections.singletonList(anthropic)).toLowerCase().contains("api_key"));
    }

    @Test public void ignoresMalformedProfilesAndUsesDefaultsForNewFields() {
        String json = "[{\"id\":\"bad id\",\"base_url\":\"x\"},"
            + "{\"id\":\"legacy\",\"provider\":\"OpenAI\","
            + "\"base_url\":\"https://api.openai.com/v1\",\"model\":\"gpt-4o-mini\"}]";
        List<ApiProfile> profiles = ApiConfigStore.parseProfiles(json);
        assertEquals(1, profiles.size());
        assertEquals("legacy", profiles.get(0).getId());
        assertEquals(ApiProfile.DEFAULT_MAX_INPUT_TOKENS, profiles.get(0).getMaxInputTokens());
        assertEquals(ApiProfile.DEFAULT_MAX_OUTPUT_TOKENS, profiles.get(0).getMaxTokens());
        assertEquals(ApiProfile.THINKING_AUTO, profiles.get(0).getThinkingStrength());
    }

    private static void assertProfileEquals(ApiProfile expected, ApiProfile actual) {
        assertEquals(expected.getId(), actual.getId());
        assertEquals(expected.getName(), actual.getName());
        assertEquals(expected.getProvider(), actual.getProvider());
        assertEquals(expected.getBaseUrl(), actual.getBaseUrl());
        assertEquals(expected.getModel(), actual.getModel());
        assertEquals(expected.getTemperature(), actual.getTemperature(), 0.0001f);
        assertEquals(expected.getMaxInputTokens(), actual.getMaxInputTokens());
        assertEquals(expected.getMaxTokens(), actual.getMaxTokens());
        assertEquals(expected.getThinkingStrength(), actual.getThinkingStrength());
        assertEquals(expected.getProtocol(), actual.getProtocol());
    }
}
