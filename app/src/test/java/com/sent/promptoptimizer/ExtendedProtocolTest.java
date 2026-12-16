package com.sent.promptoptimizer;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public final class ExtendedProtocolTest {
    @Test public void buildsAnthropicMessagesBodyAndAdaptiveThinking() throws Exception {
        ApiProfile automatic = profile("https://api.anthropic.com", "claude-sonnet-4-5", 0.3f,
            4096, 20000, ApiProfile.THINKING_AUTO, ApiProfile.PROTOCOL_ANTHROPIC_MESSAGES);
        JSONObject autoBody = new JSONObject(OpenAiCompatibleClient.buildRequestBody(automatic, "system", "user"));
        assertEquals("claude-sonnet-4-5", autoBody.getString("model"));
        assertEquals("system", autoBody.getString("system"));
        assertEquals("user", autoBody.getJSONArray("messages").getJSONObject(0).getString("content"));
        assertEquals(4096, autoBody.getInt("max_tokens"));
        assertTrue(autoBody.getBoolean("stream"));
        assertFalse(autoBody.has("thinking"));
        assertFalse(autoBody.has("output_config"));
        assertEquals(0.3, autoBody.getDouble("temperature"), 0.001);

        ApiProfile thinking = profile("https://api.anthropic.com", "claude-sonnet-4-6", 0.3f,
            4096, 20000, ApiProfile.THINKING_MEDIUM, ApiProfile.PROTOCOL_ANTHROPIC_MESSAGES);
        JSONObject thinkingBody = new JSONObject(OpenAiCompatibleClient.buildRequestBody(thinking, "system", "user"));
        assertEquals("adaptive", thinkingBody.getJSONObject("thinking").getString("type"));
        assertEquals("medium", thinkingBody.getJSONObject("output_config").getString("effort"));
        assertFalse(thinkingBody.has("temperature"));
    }

    @Test public void mapsAnthropicAdaptiveAndLegacyThinkingAndChecksOutputBudget() throws Exception {
        ApiProfile sonnet46 = profile("https://api.anthropic.com", "claude-sonnet-4-6", 0.2f,
            4096, 20000, ApiProfile.THINKING_HIGH, ApiProfile.PROTOCOL_ANTHROPIC_MESSAGES);
        JSONObject adaptive = new JSONObject(OpenAiCompatibleClient.buildRequestBody(sonnet46, "sys", "usr"));
        assertEquals("adaptive", adaptive.getJSONObject("thinking").getString("type"));
        assertEquals("high", adaptive.getJSONObject("output_config").getString("effort"));
        assertFalse(adaptive.has("temperature"));

        ApiProfile opusFuture = profile("https://api.anthropic.com", "claude-opus-5-0", 0.2f,
            4096, 20000, ApiProfile.THINKING_LOW, ApiProfile.PROTOCOL_ANTHROPIC_MESSAGES);
        JSONObject future = new JSONObject(OpenAiCompatibleClient.buildRequestBody(opusFuture, "sys", "usr"));
        assertEquals("adaptive", future.getJSONObject("thinking").getString("type"));

        ApiProfile sonnet47 = profile("https://api.anthropic.com", "claude-sonnet-4-7", 0.2f,
            4096, 20000, ApiProfile.THINKING_MEDIUM, ApiProfile.PROTOCOL_ANTHROPIC_MESSAGES);
        JSONObject newerThan46 = new JSONObject(OpenAiCompatibleClient.buildRequestBody(sonnet47, "sys", "usr"));
        assertEquals("adaptive", newerThan46.getJSONObject("thinking").getString("type"));
        assertFalse(newerThan46.getJSONObject("thinking").has("budget_tokens"));

        ApiProfile sonnet45 = profile("https://api.anthropic.com", "claude-sonnet-4-5", 0.2f,
            9000, 20000, ApiProfile.THINKING_HIGH, ApiProfile.PROTOCOL_ANTHROPIC_MESSAGES);
        JSONObject manual45 = new JSONObject(OpenAiCompatibleClient.buildRequestBody(sonnet45, "sys", "usr"));
        assertEquals("enabled", manual45.getJSONObject("thinking").getString("type"));
        assertEquals(8192, manual45.getJSONObject("thinking").getInt("budget_tokens"));
        assertFalse(manual45.has("output_config"));

        ApiProfile sonnet37 = profile("https://api.anthropic.com", "claude-3-7-sonnet-20250219", 0.2f,
            5000, 20000, ApiProfile.THINKING_MEDIUM, ApiProfile.PROTOCOL_ANTHROPIC_MESSAGES);
        JSONObject manual37 = new JSONObject(OpenAiCompatibleClient.buildRequestBody(sonnet37, "sys", "usr"));
        assertEquals(4096, manual37.getJSONObject("thinking").getInt("budget_tokens"));

        ApiProfile sonnet37Low = profile("https://api.anthropic.com", "claude-3-7-sonnet", 0.2f,
            1025, 20000, ApiProfile.THINKING_LOW, ApiProfile.PROTOCOL_ANTHROPIC_MESSAGES);
        JSONObject manual37Low = new JSONObject(OpenAiCompatibleClient.buildRequestBody(sonnet37Low, "sys", "usr"));
        assertEquals(1024, manual37Low.getJSONObject("thinking").getInt("budget_tokens"));

        ApiProfile tooSmall = profile("https://api.anthropic.com", "claude-sonnet-4-5", 0.2f,
            1024, 20000, ApiProfile.THINKING_LOW, ApiProfile.PROTOCOL_ANTHROPIC_MESSAGES);
        try {
            OpenAiCompatibleClient.buildRequestBody(tooSmall, "sys", "usr");
            fail("Legacy thinking budget must remain below max_tokens");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("必须大于 Anthropic 思考预算"));
        }
    }

    @Test public void rejectsManualThinkingOutputLimitsBeforeConnectingForEveryStrength() throws Exception {
        String[] strengths = {ApiProfile.THINKING_LOW, ApiProfile.THINKING_MEDIUM, ApiProfile.THINKING_HIGH};
        int[] budgets = {1024, 4096, 8192};
        String[] protocols = {ApiProfile.PROTOCOL_ANTHROPIC_MESSAGES, ApiProfile.PROTOCOL_GEMINI};
        String[] models = {"claude-sonnet-4-5", "gemini-2.5-flash"};
        String[] providers = {"Anthropic", "Gemini"};
        for (int p = 0; p < protocols.length; p++) {
            for (int strength = 0; strength < strengths.length; strength++) {
                for (int maxOutput : new int[] {budgets[strength] - 1, budgets[strength]}) {
                    ApiProfile limited = profile("http://127.0.0.1:1", models[p], 0.4f,
                        maxOutput, 20000, strengths[strength], protocols[p]);
                    try {
                        OpenAiCompatibleClient.generate(limited, "", "short input",
                            PromptOptimizer.getScenario(0), PromptOptimizer.getStyle(0));
                        fail("A manual thinking budget must leave room for the final answer");
                    } catch (IllegalArgumentException expected) {
                        assertTrue(expected.getMessage(), expected.getMessage().contains(
                            "必须大于 " + providers[p] + " 思考预算（" + budgets[strength] + "）"));
                    }
                }
            }
        }
    }

    @Test public void buildsGeminiBodyAndChecksThinkingOutputBudget() throws Exception {
        ApiProfile gemini25 = profile("https://generativelanguage.googleapis.com/v1beta", "gemini-2.5-flash",
            0.4f, 2048, 20000, ApiProfile.THINKING_LOW, ApiProfile.PROTOCOL_GEMINI);
        JSONObject body = new JSONObject(OpenAiCompatibleClient.buildRequestBody(gemini25, "system prompt", "user prompt"));
        assertEquals("system prompt", body.getJSONObject("systemInstruction")
            .getJSONArray("parts").getJSONObject(0).getString("text"));
        assertEquals("user", body.getJSONArray("contents").getJSONObject(0).getString("role"));
        assertEquals("user prompt", body.getJSONArray("contents").getJSONObject(0)
            .getJSONArray("parts").getJSONObject(0).getString("text"));
        JSONObject config = body.getJSONObject("generationConfig");
        assertEquals(2048, config.getInt("maxOutputTokens"));
        assertEquals(1024, config.getJSONObject("thinkingConfig").getInt("thinkingBudget"));
        assertFalse(body.has("messages"));

        ApiProfile gemini3 = profile("https://generativelanguage.googleapis.com/v1beta", "gemini-3.1-pro",
            0.4f, 2048, 20000, ApiProfile.THINKING_HIGH, ApiProfile.PROTOCOL_GEMINI);
        JSONObject gemini3Body = new JSONObject(OpenAiCompatibleClient.buildRequestBody(gemini3, "sys", "usr"));
        assertEquals("HIGH", gemini3Body.getJSONObject("generationConfig")
            .getJSONObject("thinkingConfig").getString("thinkingLevel"));
        assertFalse(gemini3Body.getJSONObject("generationConfig").getJSONObject("thinkingConfig")
            .has("thinkingBudget"));

        ApiProfile gemini3ProMedium = profile("https://generativelanguage.googleapis.com/v1beta", "gemini-3-pro-preview",
            0.4f, 2048, 20000, ApiProfile.THINKING_MEDIUM, ApiProfile.PROTOCOL_GEMINI);
        JSONObject proMediumBody = new JSONObject(OpenAiCompatibleClient.buildRequestBody(gemini3ProMedium, "sys", "usr"));
        assertEquals("HIGH", proMediumBody.getJSONObject("generationConfig")
            .getJSONObject("thinkingConfig").getString("thinkingLevel"));

        for (String model : new String[] {"gemini-3-flash-preview", "gemini-3.1-pro-preview", "gemini-3.1-flash-lite-preview"}) {
            ApiProfile mediumProfile = profile("https://generativelanguage.googleapis.com/v1beta", model,
                0.4f, 2048, 20000, ApiProfile.THINKING_MEDIUM, ApiProfile.PROTOCOL_GEMINI);
            JSONObject mediumBody = new JSONObject(OpenAiCompatibleClient.buildRequestBody(mediumProfile, "sys", "usr"));
            assertEquals(model + " supports MEDIUM", "MEDIUM", mediumBody.getJSONObject("generationConfig")
                .getJSONObject("thinkingConfig").getString("thinkingLevel"));
        }

        ApiProfile unknownAutomatic = profile("https://generativelanguage.googleapis.com/v1beta", "gemini-experimental-unknown",
            0.4f, 2048, 20000, ApiProfile.THINKING_AUTO, ApiProfile.PROTOCOL_GEMINI);
        JSONObject unknownAutoBody = new JSONObject(OpenAiCompatibleClient.buildRequestBody(unknownAutomatic, "sys", "usr"));
        assertFalse(unknownAutoBody.getJSONObject("generationConfig").has("thinkingConfig"));

        ApiProfile unknownModel = profile("https://generativelanguage.googleapis.com/v1beta", "gemini-experimental-unknown",
            0.4f, 2048, 20000, ApiProfile.THINKING_LOW, ApiProfile.PROTOCOL_GEMINI);
        try {
            OpenAiCompatibleClient.buildRequestBody(unknownModel, "sys", "usr");
            fail("Unknown thinking model capability should be explicit");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("兼容性尚未确认"));
        }

        ApiProfile tooSmall = profile("https://generativelanguage.googleapis.com/v1beta", "gemini-2.5-flash",
            0.4f, 1024, 20000, ApiProfile.THINKING_LOW, ApiProfile.PROTOCOL_GEMINI);
        try {
            OpenAiCompatibleClient.buildRequestBody(tooSmall, "system", "user");
            fail("Thinking budget must leave output budget for the answer");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("必须大于 Gemini 思考预算"));
        }
    }

    @Test public void mapsThinkingStrengthForChatAndResponsesWithoutChangingAutoShape() throws Exception {
        ApiProfile chatThinking = profile("https://api.example/v1", "o3-mini", 0.8f,
            3072, 20000, ApiProfile.THINKING_HIGH, ApiProfile.PROTOCOL_CHAT_COMPLETIONS);
        JSONObject chat = new JSONObject(OpenAiCompatibleClient.buildRequestBody(chatThinking, "sys", "usr"));
        assertEquals("high", chat.getString("reasoning_effort"));
        assertEquals(3072, chat.getInt("max_completion_tokens"));
        assertFalse(chat.has("max_tokens"));
        assertFalse(chat.has("temperature"));

        ApiProfile responsesThinking = profile("https://api.openai.com/v1", "o3", 0.8f,
            3072, 20000, ApiProfile.THINKING_LOW, ApiProfile.PROTOCOL_RESPONSES);
        JSONObject responses = new JSONObject(OpenAiCompatibleClient.buildRequestBody(responsesThinking, "sys", "usr"));
        assertEquals("low", responses.getJSONObject("reasoning").getString("effort"));
        assertEquals(3072, responses.getInt("max_output_tokens"));
        assertFalse(responses.has("temperature"));

        ApiProfile auto = profile("https://api.example/v1", "chat-model", 0.8f,
            3072, 20000, ApiProfile.THINKING_AUTO, ApiProfile.PROTOCOL_CHAT_COMPLETIONS);
        JSONObject legacy = new JSONObject(OpenAiCompatibleClient.buildRequestBody(auto, "sys", "usr"));
        assertEquals(0.8, legacy.getDouble("temperature"), 0.001);
        assertEquals(3072, legacy.getInt("max_tokens"));
        assertFalse(legacy.has("reasoning_effort"));
    }

    @Test public void estimatesCombinedInputAndRejectsOverBudgetBeforeConnecting() throws Exception {
        assertEquals(4, OpenAiCompatibleClient.estimateInputTokens("hello", "你好"));
        String tooLong = "界".repeat(1200);
        ApiProfile limited = profile("http://127.0.0.1:1/v1", "offline", 0.5f,
            128, 1024, ApiProfile.THINKING_AUTO, ApiProfile.PROTOCOL_CHAT_COMPLETIONS);
        int estimate = OpenAiCompatibleClient.estimateInputTokens("system", tooLong);
        assertTrue(estimate > limited.getMaxInputTokens());
        try {
            OpenAiCompatibleClient.generate(limited, "", tooLong,
                PromptOptimizer.getScenario(0), PromptOptimizer.getStyle(0));
            fail("The oversized prompt must fail before creating a connection");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("超过最大输入上下文 1024 tokens"));
            assertTrue(expected.getMessage(), expected.getMessage().contains("估算约"));
        }
    }

    @Test public void parsesAnthropicJsonAndSseTextOnlyAndRequiresMessageStop() throws Exception {
        String json = "{\"stop_reason\":\"end_turn\",\"content\":["
            + "{\"type\":\"thinking\",\"thinking\":\"hidden thought\"},"
            + "{\"type\":\"text\",\"text\":\"Anthropic JSON answer\"}]}";
        assertEquals("Anthropic JSON answer", OpenAiCompatibleClient.parseAnthropicStream(json));

        String stream = "event: message_start\ndata: {\"type\":\"message_start\"}\n\n"
            + "event: content_block_delta\ndata: {\"type\":\"content_block_delta\",\"delta\":{\"type\":\"thinking_delta\",\"thinking\":\"hidden\"}}\n\n"
            + "event: content_block_delta\ndata: {\"type\":\"content_block_delta\",\"delta\":{\"type\":\"text_delta\",\"text\":\"Anthropic answer\"}}\n\n"
            + "event: message_delta\ndata: {\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"}}\n\n"
            + "event: message_stop\ndata: {\"type\":\"message_stop\"}\n\n";
        assertEquals("Anthropic answer", OpenAiCompatibleClient.parseAnthropicStream(stream));

        assertProtocolFailure(() -> OpenAiCompatibleClient.parseAnthropicStream(
            "event: content_block_delta\ndata: {\"type\":\"content_block_delta\",\"delta\":{\"type\":\"text_delta\",\"text\":\"partial\"}}\n\n"),
            "完成标记前中断");
        assertProtocolFailure(() -> OpenAiCompatibleClient.parseAnthropicStream(
            "event: message_delta\ndata: {\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"max_tokens\"}}\n\n"),
            "max_tokens 上限");
        assertProtocolFailure(() -> OpenAiCompatibleClient.parseAnthropicStream(
            "event: error\ndata: {\"type\":\"error\",\"error\":{\"type\":\"invalid_request_error\",\"message\":\"bad request\"}}\n\n"),
            "invalid_request_error");
        assertProtocolFailure(() -> OpenAiCompatibleClient.parseAnthropic(
            "{\"stop_reason\":\"max_tokens\",\"content\":[{\"type\":\"text\",\"text\":\"partial\"}]}"),
            "max_tokens 上限");
    }

    @Test public void anthropicRejectsNonFinalStopReasonsAndReadsInitialTextBlock() throws Exception {
        for (String stopReason : new String[] {"tool_use", "pause_turn", "refusal"}) {
            String json = new JSONObject().put("stop_reason", stopReason)
                .put("content", new JSONArray().put(new JSONObject().put("type", "text").put("text", "not final")))
                .toString();
            assertProtocolFailure(() -> OpenAiCompatibleClient.parseAnthropic(json), "未正常结束");

            JSONObject delta = new JSONObject().put("type", "message_delta")
                .put("delta", new JSONObject().put("stop_reason", stopReason));
            String sse = "event: message_delta\ndata: " + delta + "\n\n";
            assertProtocolFailure(() -> OpenAiCompatibleClient.parseAnthropicStream(sse), "未正常结束");
        }

        JSONObject initialBlock = new JSONObject().put("type", "content_block_start")
            .put("content_block", new JSONObject().put("type", "text").put("text", "initial "));
        JSONObject textDelta = new JSONObject().put("type", "content_block_delta")
            .put("delta", new JSONObject().put("type", "text_delta").put("text", "text"));
        JSONObject finalReason = new JSONObject().put("type", "message_delta")
            .put("delta", new JSONObject().put("stop_reason", "stop_sequence"));
        JSONObject stop = new JSONObject().put("type", "message_stop");
        String sse = "event: content_block_start\ndata: " + initialBlock + "\n\n"
            + "event: content_block_delta\ndata: " + textDelta + "\n\n"
            + "event: message_delta\ndata: " + finalReason + "\n\n"
            + "event: message_stop\ndata: " + stop + "\n\n";
        assertEquals("initial text", OpenAiCompatibleClient.parseAnthropicStream(sse));
        String stopSequenceJson = new JSONObject().put("stop_reason", "stop_sequence")
            .put("content", new JSONArray().put(new JSONObject().put("type", "text")
                .put("text", "stop_sequence answer"))).toString();
        assertEquals("stop_sequence answer", OpenAiCompatibleClient.parseAnthropic(stopSequenceJson));
    }

    @Test public void rejectsAnthropicResponsesMissingANormalStopReason() throws Exception {
        String missingReason = new JSONObject().put("content", new JSONArray()
            .put(new JSONObject().put("type", "text").put("text", "not final"))).toString();
        assertProtocolFailure(() -> OpenAiCompatibleClient.parseAnthropic(missingReason), "缺少 end_turn 或 stop_sequence");

        JSONObject initialBlock = new JSONObject().put("type", "content_block_start")
            .put("content_block", new JSONObject().put("type", "text").put("text", "not final"));
        JSONObject stop = new JSONObject().put("type", "message_stop");
        String noReasonStream = "event: content_block_start\ndata: " + initialBlock + "\n\n"
            + "event: message_stop\ndata: " + stop + "\n\n";
        assertProtocolFailure(() -> OpenAiCompatibleClient.parseAnthropicStream(noReasonStream),
            "缺少 end_turn 或 stop_sequence");
    }

    @Test public void parsesGeminiJsonAndSseWithoutThoughtAndRequiresStop() throws Exception {
        String json = "{\"candidates\":[{\"content\":{\"parts\":["
            + "{\"text\":\"hidden thought\",\"thought\":true},"
            + "{\"text\":\"Gemini JSON answer\"}]},\"finishReason\":\"STOP\"}]}";
        assertEquals("Gemini JSON answer", OpenAiCompatibleClient.parseGeminiStream(json));

        String stream = "data: {\"candidates\":[{\"content\":{\"parts\":["
            + "{\"text\":\"thought\",\"thought\":true},{\"text\":\"Gemini \"}]}}]}\n\n"
            + "data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"SSE answer\"}]},\"finishReason\":\"STOP\"}]}\n\n";
        assertEquals("Gemini SSE answer", OpenAiCompatibleClient.parseGeminiStream(stream));
        assertProtocolFailure(() -> OpenAiCompatibleClient.parseGeminiStream(
            "data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"partial\"}]}}]}\n\n"),
            "完成标记前中断");
        assertProtocolFailure(() -> OpenAiCompatibleClient.parseGeminiStream(
            "data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"partial\"}]},\"finishReason\":\"MAX_TOKENS\"}]}\n\n"),
            "maxOutputTokens 上限");
        assertProtocolFailure(() -> OpenAiCompatibleClient.parseGeminiStream(
            "data: {\"promptFeedback\":{\"blockReason\":\"SAFETY\"}}\n\n"), "SAFETY");
        assertProtocolFailure(() -> OpenAiCompatibleClient.parseGemini(
            "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"x\"}]},\"finishReason\":\"SAFETY\"}]}"),
            "SAFETY");
    }

    @Test public void sendsAnthropicAndGeminiSseThroughHttpResponseReader() throws Exception {
        try (ServerSocket anthropic = new ServerSocket(0)) {
            AtomicReference<String> request = new AtomicReference<>("");
            AtomicReference<Throwable> failure = new AtomicReference<>();
            String textEvent = new JSONObject().put("type", "content_block_delta")
                .put("delta", new JSONObject().put("type", "text_delta").put("text", "Anthropic HTTP SSE")).toString();
            String deltaEvent = new JSONObject().put("type", "message_delta")
                .put("delta", new JSONObject().put("stop_reason", "end_turn")).toString();
            String stopEvent = new JSONObject().put("type", "message_stop").toString();
            String events = "event: content_block_delta\ndata: " + textEvent + "\n\n"
                + "event: message_delta\ndata: " + deltaEvent + "\n\n"
                + "event: message_stop\ndata: " + stopEvent + "\n\n";
            Thread worker = new Thread(() -> serveOne(anthropic, request, failure,
                "text/event-stream; charset=utf-8", events));
            worker.start();
            ApiProfile profile = profile("http://127.0.0.1:" + anthropic.getLocalPort(), "claude-sonnet-4-5", 0.2f,
                2048, 20000, ApiProfile.THINKING_AUTO, ApiProfile.PROTOCOL_ANTHROPIC_MESSAGES);
            assertEquals("Anthropic HTTP SSE", OpenAiCompatibleClient.generate(profile, "anthropic-sse-key", "input",
                PromptOptimizer.getScenario(0), PromptOptimizer.getStyle(0)));
            worker.join(3000);
            assertTrue(request.get().startsWith("POST /v1/messages HTTP/1.1"));
            assertEquals(null, failure.get());
        }
        try (ServerSocket gemini = new ServerSocket(0)) {
            AtomicReference<String> request = new AtomicReference<>("");
            AtomicReference<Throwable> failure = new AtomicReference<>();
            JSONObject candidate = new JSONObject().put("content", new JSONObject().put("parts", new JSONArray()
                .put(new JSONObject().put("text", "private reasoning").put("thought", true))
                .put(new JSONObject().put("text", "Gemini HTTP SSE"))))
                .put("finishReason", "STOP");
            String events = "data: " + new JSONObject().put("candidates", new JSONArray().put(candidate)).toString()
                + "\n\n";
            Thread worker = new Thread(() -> serveOne(gemini, request, failure,
                "text/event-stream; charset=utf-8", events));
            worker.start();
            ApiProfile profile = profile("http://127.0.0.1:" + gemini.getLocalPort() + "/v1beta", "gemini-2.5-flash",
                0.5f, 2048, 20000, ApiProfile.THINKING_AUTO, ApiProfile.PROTOCOL_GEMINI);
            assertEquals("Gemini HTTP SSE", OpenAiCompatibleClient.generate(profile, "gemini-sse-key", "input",
                PromptOptimizer.getScenario(0), PromptOptimizer.getStyle(0)));
            worker.join(3000);
            assertTrue(request.get().startsWith("POST /v1beta/models/gemini-2.5-flash:streamGenerateContent?alt=sse HTTP/1.1"));
            assertEquals(null, failure.get());
        }
    }

    @Test public void sendsAnthropicHeadersPathBodyAndRedactsExactSecret() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            AtomicReference<String> request = new AtomicReference<>("");
            AtomicReference<Throwable> failure = new AtomicReference<>();
            String token = "anthropic-private-fixture-token";
            Thread worker = new Thread(() -> serveOne(server, request, failure,
                "application/json; charset=utf-8",
                "{\"stop_reason\":\"end_turn\",\"content\":[{\"type\":\"text\",\"text\":\"echo "
                    + token + "\"}]}"));
            worker.start();
            ApiProfile profile = profile("http://127.0.0.1:" + server.getLocalPort(), "claude-sonnet-4-5", 0.2f,
                2048, 20000, ApiProfile.THINKING_AUTO, ApiProfile.PROTOCOL_ANTHROPIC_MESSAGES);
            String answer = OpenAiCompatibleClient.generate(profile, token, "原始想法",
                PromptOptimizer.getScenario(0), PromptOptimizer.getStyle(0));
            worker.join(3000);
            assertEquals("echo [隐藏]", answer);
            assertEquals(null, failure.get());
            String raw = request.get();
            assertTrue(raw.startsWith("POST /v1/messages HTTP/1.1"));
            assertTrue(raw.toLowerCase().contains("x-api-key: " + token));
            assertTrue(raw.toLowerCase().contains("anthropic-version: 2023-06-01"));
            assertFalse(raw.toLowerCase().contains("authorization:"));
            JSONObject body = requestBody(raw);
            assertEquals("claude-sonnet-4-5", body.getString("model"));
            assertEquals(2048, body.getInt("max_tokens"));
            assertTrue(body.getBoolean("stream"));
            assertEquals("原始想法", body.getJSONArray("messages").getJSONObject(0).getString("content"));
        }
    }

    @Test public void sendsGeminiUrlHeaderAndGenerateContentJsonBody() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            AtomicReference<String> request = new AtomicReference<>("");
            AtomicReference<Throwable> failure = new AtomicReference<>();
            Thread worker = new Thread(() -> serveOne(server, request, failure,
                "application/json; charset=utf-8",
                "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"Gemini answer\"}]},\"finishReason\":\"STOP\"}]}"));
            worker.start();
            String token = "gemini-private-key";
            ApiProfile profile = profile("http://127.0.0.1:" + server.getLocalPort() + "/v1beta", "gemini-2.5-flash",
                0.5f, 2048, 20000, ApiProfile.THINKING_AUTO, ApiProfile.PROTOCOL_GEMINI);
            assertEquals("Gemini answer", OpenAiCompatibleClient.generate(profile, token, "Gemini input",
                PromptOptimizer.getScenario(0), PromptOptimizer.getStyle(0)));
            worker.join(3000);
            assertEquals(null, failure.get());
            String raw = request.get();
            assertTrue(raw.startsWith("POST /v1beta/models/gemini-2.5-flash:streamGenerateContent?alt=sse HTTP/1.1"));
            assertTrue(raw.toLowerCase().contains("x-goog-api-key: " + token));
            assertFalse(raw.toLowerCase().contains("authorization:"));
            assertFalse(raw.substring(0, raw.indexOf("\r\n\r\n")).contains("key="));
            JSONObject body = requestBody(raw);
            assertEquals("Gemini input", body.getJSONArray("contents").getJSONObject(0)
                .getJSONArray("parts").getJSONObject(0).getString("text"));
            assertEquals(2048, body.getJSONObject("generationConfig").getInt("maxOutputTokens"));
            assertFalse(body.getJSONObject("generationConfig").has("thinkingConfig"));
        }
    }

    @Test public void fetchesAnthropicAndGeminiModelDirectoriesWithProtocolAuthentication() throws Exception {
        try (ServerSocket anthropic = new ServerSocket(0)) {
            AtomicReference<String> request = new AtomicReference<>("");
            AtomicReference<Throwable> failure = new AtomicReference<>();
            Thread worker = new Thread(() -> serveOne(anthropic, request, failure,
                "application/json; charset=utf-8", "{\"data\":[{\"id\":\"claude-3-7-sonnet\"}]}"));
            worker.start();
            ApiProfile profile = profile("http://127.0.0.1:" + anthropic.getLocalPort(), "model", 0.5f,
                256, 20000, ApiProfile.THINKING_AUTO, ApiProfile.PROTOCOL_ANTHROPIC_MESSAGES);
            assertEquals(Arrays.asList("claude-3-7-sonnet"), OpenAiCompatibleClient.fetchModels(profile,
                "anthropic-models-key", new OpenAiCompatibleClient.Call()));
            worker.join(3000);
            assertTrue(request.get().startsWith("GET /v1/models HTTP/1.1"));
            assertTrue(request.get().toLowerCase().contains("x-api-key: anthropic-models-key"));
            assertTrue(request.get().toLowerCase().contains("anthropic-version: 2023-06-01"));
            assertEquals(null, failure.get());
        }
        try (ServerSocket gemini = new ServerSocket(0)) {
            AtomicReference<String> request = new AtomicReference<>("");
            AtomicReference<Throwable> failure = new AtomicReference<>();
            Thread worker = new Thread(() -> serveOne(gemini, request, failure,
                "application/json; charset=utf-8", "{\"models\":[{\"name\":\"models/gemini-2.5-flash\"}]}"));
            worker.start();
            ApiProfile profile = profile("http://127.0.0.1:" + gemini.getLocalPort() + "/v1beta", "model", 0.5f,
                256, 20000, ApiProfile.THINKING_AUTO, ApiProfile.PROTOCOL_GEMINI);
            assertEquals(Arrays.asList("models/gemini-2.5-flash"), OpenAiCompatibleClient.fetchModels(profile,
                "gemini-models-key", new OpenAiCompatibleClient.Call()));
            worker.join(3000);
            assertTrue(request.get().startsWith("GET /v1beta/models HTTP/1.1"));
            assertTrue(request.get().toLowerCase().contains("x-goog-api-key: gemini-models-key"));
            assertFalse(request.get().substring(0, request.get().indexOf("\r\n\r\n")).contains("key="));
            assertEquals(null, failure.get());
        }
    }

    private static ApiProfile profile(String url, String model, float temperature, int maxTokens,
                                      int maxInputTokens, String thinking, String protocol) {
        return new ApiProfile("extended-test", "Extended test", ApiProfile.providerFor(url), url, model,
            temperature, maxInputTokens, maxTokens, thinking, protocol);
    }

    private static void assertProtocolFailure(IoOperation operation, String expected) {
        try {
            operation.run();
            fail("Expected protocol parsing to fail with: " + expected);
        } catch (IOException exception) {
            assertTrue("Expected '" + expected + "' in: " + exception.getMessage(),
                exception.getMessage().contains(expected));
        }
    }

    private interface IoOperation { void run() throws IOException; }

    private static JSONObject requestBody(String raw) throws Exception {
        int separator = raw.indexOf("\r\n\r\n");
        if (separator < 0) throw new IOException("Test server did not capture complete HTTP headers");
        return new JSONObject(raw.substring(separator + 4));
    }

    private static void serveOne(ServerSocket server, AtomicReference<String> request,
                                 AtomicReference<Throwable> failure, String contentType, String body) {
        try (Socket socket = server.accept()) {
            socket.setSoTimeout(3000);
            BufferedInputStream input = new BufferedInputStream(socket.getInputStream());
            ByteArrayOutputStream headers = new ByteArrayOutputStream();
            int match = 0;
            int[] delimiter = {13, 10, 13, 10};
            while (headers.size() < 32768 && match < 4) {
                int next = input.read();
                if (next < 0) break;
                headers.write(next);
                match = next == delimiter[match] ? match + 1 : (next == 13 ? 1 : 0);
            }
            String headerText = headers.toString("UTF-8");
            int length = 0;
            for (String line : headerText.split("\\r?\\n")) {
                if (line.toLowerCase().startsWith("content-length:")) {
                    length = Integer.parseInt(line.substring(line.indexOf(':') + 1).trim());
                }
            }
            byte[] requestBody = new byte[length];
            int offset = 0;
            while (offset < length) {
                int read = input.read(requestBody, offset, length - offset);
                if (read < 0) break;
                offset += read;
            }
            request.set(headerText + new String(requestBody, 0, offset, StandardCharsets.UTF_8));
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            java.io.OutputStream output = socket.getOutputStream();
            output.write(("HTTP/1.1 200 OK\r\n"
                + "Content-Type: " + contentType + "\r\n"
                + "Content-Length: " + bytes.length + "\r\n"
                + "Connection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            output.write(bytes);
            output.flush();
        } catch (Throwable throwable) {
            failure.set(throwable);
        }
    }
}
