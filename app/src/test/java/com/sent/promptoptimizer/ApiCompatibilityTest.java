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

public final class ApiCompatibilityTest {
    @Test public void constructsChatCompletionsEndpointFromRootAndCustomPrefix() {
        assertEquals("https://api.openai.com/v1/chat/completions",
            profile("https://api.openai.com/v1", "gpt-4o-mini", 0.7f, 2048).getChatCompletionsUrl());
        assertEquals("https://gateway.example/team/compat/chat/completions",
            profile("https://gateway.example/team/compat", "team/model", 0f, 32).getChatCompletionsUrl());
        assertEquals("https://gateway.example/v1/chat/completions",
            profile("https://gateway.example", "model", 1.2f, 8192).getChatCompletionsUrl());
        assertEquals("https://gateway.example/v1/chat/completions",
            profile("https://gateway.example/v1/chat/completions", "model", 1.2f, 8192).getChatCompletionsUrl());
    }

    @Test public void constructsResponsesAndModelsEndpointsFromRootsAndExistingPaths() {
        ApiProfile root = profile("https://api.openai.com/v1", "gpt-4o-mini", 0.7f, 2048,
            ApiProfile.PROTOCOL_RESPONSES);
        assertEquals("https://api.openai.com/v1/responses", root.getEndpointUrl());
        assertEquals("https://api.openai.com/v1/models", root.getModelsUrl());
        ApiProfile custom = profile("https://gateway.example/team/compat", "team/model", 0.7f, 128,
            ApiProfile.PROTOCOL_RESPONSES);
        assertEquals("https://gateway.example/team/compat/responses", custom.getEndpointUrl());
        assertEquals("https://gateway.example/team/compat/models", custom.getModelsUrl());
        ApiProfile full = profile("https://gateway.example/v1/responses", "team/model", 0.7f, 128,
            ApiProfile.PROTOCOL_RESPONSES);
        assertEquals("https://gateway.example/v1/responses", full.getEndpointUrl());
        assertEquals("https://gateway.example/v1/models", full.getModelsUrl());
    }

    @Test public void constructsAnthropicAndGeminiEndpointsAndCatalogues() {
        ApiProfile anthropicRoot = new ApiProfile(ApiProfile.PROVIDER_ANTHROPIC,
            "https://api.anthropic.com", "claude-sonnet-4-5", 0.7f, 2048,
            ApiProfile.PROTOCOL_ANTHROPIC_MESSAGES);
        assertEquals("https://api.anthropic.com/v1/messages", anthropicRoot.getEndpointUrl());
        assertEquals("https://api.anthropic.com/v1/models", anthropicRoot.getModelsUrl());

        ApiProfile gemini = new ApiProfile(ApiProfile.PROVIDER_GEMINI,
            "https://generativelanguage.googleapis.com/v1beta", "models/gemini-2.5-flash", 0.7f, 2048,
            ApiProfile.PROTOCOL_GEMINI);
        assertEquals("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:streamGenerateContent?alt=sse",
            gemini.getEndpointUrl());
        assertEquals("https://generativelanguage.googleapis.com/v1beta/models", gemini.getModelsUrl());
    }

    @Test public void recognizesProviderPresetsAndLocalEmulatorHost() {
        assertEquals("OpenAI", ApiProfile.providerFor("https://api.openai.com/v1"));
        assertEquals("DeepSeek", ApiProfile.providerFor("https://api.deepseek.com/v1"));
        assertEquals("OpenRouter", ApiProfile.providerFor("https://openrouter.ai/api/v1"));
        assertEquals("Ollama / 本地模型", ApiProfile.providerFor("http://10.0.2.2:11434/v1"));
        assertEquals("自定义兼容 API", ApiProfile.providerFor("https://ai.example.com/v2"));
    }

    @Test public void limitsCleartextHttpHostsToLocalAndPrivateAddresses() throws Exception {
        assertTrue(profile("http://localhost:18765/v1", "model", 0.5f, 128).isHttpHostLocalOrPrivate());
        assertTrue(profile("http://mock.local:18765/v1", "model", 0.5f, 128).isHttpHostLocalOrPrivate());
        assertTrue(profile("http://10.0.2.2:18765/v1", "model", 0.5f, 128).isHttpHostLocalOrPrivate());
        assertTrue(profile("http://172.31.4.8/v1", "model", 0.5f, 128).isHttpHostLocalOrPrivate());
        assertTrue(profile("http://192.168.1.20/v1", "model", 0.5f, 128).isHttpHostLocalOrPrivate());
        assertTrue(profile("http://[fd00::1]:8080/v1", "model", 0.5f, 128).isHttpHostLocalOrPrivate());
        assertFalse(profile("http://172.32.1.1/v1", "model", 0.5f, 128).isHttpHostLocalOrPrivate());
        assertFalse(profile("http://api.example.com/v1", "model", 0.5f, 128).isHttpHostLocalOrPrivate());
        assertFalse(profile("https://api.example.com/v1", "model", 0.5f, 128).isHttpHostLocalOrPrivate());

        ApiProfile publicHttp = profile("http://public.example.invalid/v1", "model", 0.5f, 128);
        try {
            OpenAiCompatibleClient.generate(publicHttp, "fixture-key", "input",
                PromptOptimizer.getScenario(0), PromptOptimizer.getStyle(0));
            fail("Public HTTP endpoints must be rejected before network access");
        } catch (IOException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("明文 HTTP 仅允许"));
        }
    }

    @Test public void rejectsUnsafeOrMalformedConnectionProfiles() {
        assertInvalid(() -> profile("", "model", 0.7f, 128));
        assertInvalid(() -> profile("file://server/models", "model", 0.7f, 128));
        assertInvalid(() -> profile("https://user:secret@example.com/v1", "model", 0.7f, 128));
        assertInvalid(() -> profile("https://example.com/v1?token=abc", "model", 0.7f, 128));
        assertInvalid(() -> profile("https://example.com/v1#fragment", "model", 0.7f, 128));
        assertInvalid(() -> profile("https://example.com:70000/v1", "model", 0.7f, 128));
        assertInvalid(() -> profile("https://example.com/v1", "\nInjected-Header", 0.7f, 128));
    }

    @Test public void validatesGenerationParametersAndAllowsFullTemperatureRange() {
        assertEquals(0f, profile("https://ai.example/v1", "model", 0f, 32).getTemperature(), 0f);
        assertEquals(2f, profile("https://ai.example/v1", "model", 2f, 65536).getTemperature(), 0f);
        assertInvalid(() -> ApiProfile.validateTemperature(Float.NaN));
        assertInvalid(() -> ApiProfile.validateTemperature(-0.01f));
        assertInvalid(() -> ApiProfile.validateTemperature(2.01f));
        assertInvalid(() -> ApiProfile.validateMaxTokens(31));
        assertEquals(65537, ApiProfile.validateMaxTokens(65537));
        assertInvalid(() -> ApiProfile.validateMaxTokens(1048577));
        assertEquals(128000, ApiProfile.validateMaxInputTokens(128000));
        assertInvalid(() -> ApiProfile.validateMaxInputTokens(1023));
        assertInvalid(() -> ApiProfile.validateMaxInputTokens(2000001));
        assertInvalid(() -> ApiProfile.validateModel(" "));
        assertInvalid(() -> ApiConfigStore.validateKey("line1\nline2"));
    }

    @Test public void buildsCompleteUnicodeRequestForChosenScenarioAndStyle() throws Exception {
        ApiProfile profile = profile("https://gateway.example/v1", "custom/deep", 0.4f, 512);
        String system = OpenAiCompatibleClient.buildSystemMessage(
            PromptOptimizer.getScenario(1), PromptOptimizer.getStyle(2));
        String request = OpenAiCompatibleClient.buildRequestBody(profile, system, "解释数组排序 🔢");
        JSONObject json = new JSONObject(request);

        assertEquals("custom/deep", json.getString("model"));
        assertEquals(0.4, json.getDouble("temperature"), 0.001);
        assertEquals(512, json.getInt("max_tokens"));
        assertTrue(json.getBoolean("stream"));
        JSONArray messages = json.getJSONArray("messages");
        assertEquals(2, messages.length());
        assertEquals("system", messages.getJSONObject(0).getString("role"));
        assertTrue(messages.getJSONObject(0).getString("content").contains("编程开发"));
        assertTrue(messages.getJSONObject(0).getString("content").contains("分析决策"));
        assertTrue(messages.getJSONObject(0).getString("content")
            .contains("仅当任务涉及评估、选择、比较或判断时"));
        assertEquals("解释数组排序 🔢", messages.getJSONObject(1).getString("content"));
    }

    @Test public void buildsResponsesRequestWithInstructionsInputAndMaxOutputTokens() throws Exception {
        ApiProfile profile = profile("https://api.openai.com/v1", "gpt-4.1-mini", 0.6f, 4096,
            ApiProfile.PROTOCOL_RESPONSES);
        JSONObject json = new JSONObject(OpenAiCompatibleClient.buildRequestBody(profile, "请用中文回答", "整理会议纪要 ✍️"));
        assertEquals("gpt-4.1-mini", json.getString("model"));
        assertEquals("请用中文回答", json.getString("instructions"));
        assertEquals("整理会议纪要 ✍️", json.getString("input"));
        assertEquals(0.6, json.getDouble("temperature"), 0.001);
        assertEquals(4096, json.getInt("max_output_tokens"));
        assertTrue(json.getBoolean("stream"));
        assertFalse(json.has("max_tokens"));
        assertFalse(json.has("messages"));
    }

    @Test public void parsesStringAndMultimodalCompatibleResults() throws Exception {
        assertEquals("优化完成", OpenAiCompatibleClient.parseCompletion(
            "{\"choices\":[{\"message\":{\"content\":\"优化完成\"}}]}"));
        assertEquals("第一段\n第二段", OpenAiCompatibleClient.parseCompletion(
            "{\"choices\":[{\"message\":{\"content\":[{\"type\":\"text\",\"text\":\"第一段\"},{\"type\":\"text\",\"text\":\"第二段\"}]}}]}"));
    }

    @Test public void surfacesCompatibleErrorsAndRejectsEmptyOrInvalidResponses() throws Exception {
        assertContainsFailure("{\"choices\":[]}", "模型未返回答案");
        assertContainsFailure("{\"choices\":[{\"message\":{\"content\":\" \"}}]}", "空内容");
        assertContainsFailure("not json", "不是有效的 Chat Completions JSON");
        assertContainsFailure("{\"error\":{\"message\":\"bad credential\"}}", "bad credential");
    }

    @Test public void parsesResponsesOutputTextAndReportsErrors() throws Exception {
        assertEquals("第一段\n第二段", OpenAiCompatibleClient.parseResponse(
            "{\"output\":[{\"type\":\"message\",\"content\":[{\"type\":\"output_text\",\"text\":\"第一段\"},{\"type\":\"text\",\"text\":\"第二段\"}]}]}"));
        assertEquals("快捷文本", OpenAiCompatibleClient.parseResponse("{\"output_text\":\"快捷文本\",\"output\":[]}"));
        assertContainsResponseFailure("{\"error\":{\"message\":\"unsupported model\"}}", "模型接口返回错误");
        assertContainsResponseFailure("{\"output\":[]}", "未返回文本内容");
        assertContainsResponseFailure("not json", "不是有效的 OpenAI Responses JSON");
    }

    @Test public void parsesChatCompletionSseDeltasAndLegacyJsonFallback() throws Exception {
        String stream = ": connected\r\n\r\n"
            + "data: {\"choices\":[{\"delta\":{\"content\":\"你好，\"}}]}\r\n\r\n"
            + "data: {\"choices\":[{\"delta\":{\"content\":\"流式世界 ✨\"}}]}\r\n\r\n"
            + "data: [DONE]\r\n\r\n";
        assertEquals("你好，流式世界 ✨", OpenAiCompatibleClient.parseCompletionStream(stream));
        assertEquals("带 finish_reason 的收尾", OpenAiCompatibleClient.parseCompletionStream(
            "data: {\"choices\":[{\"delta\":{\"content\":\"带 finish_reason 的收尾\"},\"finish_reason\":\"stop\"}]}\n\n"));
        assertEquals("空首行仍保留换行", OpenAiCompatibleClient.parseCompletionStream(
            "data:\ndata: {\"choices\":[{\"delta\":{\"content\":\"空首行仍保留换行\"},\"finish_reason\":\"stop\"}]}\n\n"));
        assertEquals("BOM 与 CRLF", OpenAiCompatibleClient.parseCompletionStream(
            "\uFEFF: 心跳\r\n\r\ndata: {\"choices\":[{\"delta\":{\"content\":\"BOM 与 CRLF\"}}]}\r\n\r\ndata: [DONE]\r\n\r\n"));
        assertEquals("JSON 回退", OpenAiCompatibleClient.parseCompletionStream(
            "{\"choices\":[{\"message\":{\"content\":\"JSON 回退\"}}]}"));
    }

    @Test public void reportsErrorsAndEmptyChatCompletionStreams() throws Exception {
        try {
            OpenAiCompatibleClient.parseCompletionStream("data: {\"error\":{\"message\":\"gateway rejected token\"}}\n\n");
            fail("SSE error event should surface the provider message");
        } catch (IOException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("gateway rejected token"));
        }
        try {
            OpenAiCompatibleClient.parseCompletionStream(
                "event: error\ndata: {\"message\":\"gateway stream rejected\"}\n\n");
            fail("Named Chat error events should surface the provider message");
        } catch (IOException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("gateway stream rejected"));
        }
        try {
            OpenAiCompatibleClient.parseCompletionStream("data: [DONE]\n\n");
            fail("An empty SSE completion should be rejected");
        } catch (IOException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("流式 API 没有返回答案"));
        }
    }

    @Test public void parsesResponsesSseEventsAndJsonFallback() throws Exception {
        String stream = "event: response.created\ndata: {\"type\":\"response.created\"}\n\n"
            + "event: response.output_text.delta\ndata: {\"delta\":\"Responses \"}\n\n"
            + "event: response.output_text.delta\ndata: {\"delta\":\"流式输出 ✨\"}\n\n"
            + "event: response.completed\ndata: {\"response\":{\"output_text\":\"Responses 流式输出 ✨\"}}\n\n";
        assertEquals("Responses 流式输出 ✨", OpenAiCompatibleClient.parseResponseStream(stream));
        assertEquals("Responses JSON 回退", OpenAiCompatibleClient.parseResponseStream(
            "{\"output_text\":\"Responses JSON 回退\"}"));
        assertEquals("完整文本", OpenAiCompatibleClient.parseResponseStream(
            "event: response.output_text.done\ndata: {\"text\":\"完整文本\"}\n\n"
                + "event: response.completed\ndata: {\"response\":{\"output_text\":\"完整文本\"}}\n\n"));
    }

    @Test public void reportsResponsesIncompleteAndTruncatedStreams() throws Exception {
        try {
            OpenAiCompatibleClient.parseResponseStream(
                "event: response.incomplete\ndata: {\"type\":\"response.incomplete\",\"response\":{\"incomplete_details\":{\"reason\":\"max_output_tokens\"}}}\n\n");
            fail("Incomplete Responses event should fail the generation");
        } catch (IOException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("max_output_tokens"));
        }
        try {
            OpenAiCompatibleClient.parseResponseStream(
                "event: response.output_text.delta\ndata: {\"delta\":\"部分文本\"}\n\n"
                    + "data: [DONE]\n\n");
            fail("Responses [DONE] without response.completed must not succeed");
        } catch (IOException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("完成标记前中断"));
        }
        try {
            OpenAiCompatibleClient.parseResponseStream(
                "event: response.output_text.done\ndata: {\"text\":\"部分文本\"}\n\n");
            fail("output_text.done alone must not mark a response completed");
        } catch (IOException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("完成标记前中断"));
        }
    }

    @Test public void reportsTruncatedAndLengthLimitedChatStreams() throws Exception {
        try {
            OpenAiCompatibleClient.parseCompletionStream(
                "data: {\"choices\":[{\"delta\":{\"content\":\"部分内容\"}}]}\n\n");
            fail("A stream without a terminal marker must be rejected");
        } catch (IOException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("完成标记前中断"));
        }
        try {
            OpenAiCompatibleClient.parseCompletionStream(
                "data: {\"choices\":[{\"delta\":{\"content\":\"截断内容\"},\"finish_reason\":\"length\"}]}\n\n");
            fail("A length-limited result must not be presented as complete");
        } catch (IOException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("长度上限"));
        }
    }

    @Test public void reportsResponsesSseErrorsAndEmptyStreams() throws Exception {
        try {
            OpenAiCompatibleClient.parseResponseStream("event: response.failed\ndata: {\"response\":{\"error\":{\"message\":\"stream rejected\"}}}\n\n");
            fail("Failed Responses event should surface its error");
        } catch (IOException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("stream rejected"));
        }
        try {
            OpenAiCompatibleClient.parseResponseStream("event: response.created\ndata: {\"type\":\"response.created\"}\n\n");
            fail("An empty Responses stream should be rejected");
        } catch (IOException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("完成标记前中断"));
        }
    }

    @Test public void sendsRealUtf8HttpPostAndDoesNotInventAuthorizationForLocalModels() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            AtomicReference<String> request = new AtomicReference<>("");
            AtomicReference<Throwable> serverFailure = new AtomicReference<>();
            Thread worker = new Thread(() -> serveOne(server, request, serverFailure, 200,
                "{\"choices\":[{\"message\":{\"content\":\"本地模型已完成 ✨\"}}]}"));
            worker.start();

            ApiProfile profile = profile("http://127.0.0.1:" + server.getLocalPort() + "/v1", "qwen-local", 0.3f, 256);
            String answer = OpenAiCompatibleClient.generate(profile, "", "写一个本地测试 ✨",
                PromptOptimizer.getScenario(0), PromptOptimizer.getStyle(0));
            worker.join(3000);

            assertEquals("本地模型已完成 ✨", answer);
            assertEquals(null, serverFailure.get());
            String raw = request.get();
            assertTrue(raw.startsWith("POST /v1/chat/completions HTTP/1.1"));
            assertTrue(raw.toLowerCase().contains("content-type: application/json"));
            assertFalse(raw.toLowerCase().contains("authorization:"));
            assertTrue(raw.contains("写一个本地测试 ✨"));
            assertTrue(raw.contains("qwen-local"));
            assertTrue(raw.contains("\"stream\":true"));
            assertTrue(raw.toLowerCase().contains("accept: text/event-stream"));
        }
    }

    @Test public void sendsRealChatCompletionSseOverHttp() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            AtomicReference<String> request = new AtomicReference<>("");
            AtomicReference<Throwable> failure = new AtomicReference<>();
            Thread worker = new Thread(() -> serveOne(server, request, failure, 200,
                "data: {\"choices\":[{\"delta\":{\"content\":\"Chat 流式 ✨\"}}]}\n\n"
                    + "data: [DONE]\n\n"));
            worker.start();
            ApiProfile profile = profile("http://127.0.0.1:" + server.getLocalPort() + "/v1", "stream-chat", 0.5f, 512);
            String answer = OpenAiCompatibleClient.generate(profile, "", "实时接口测试",
                PromptOptimizer.getScenario(0), PromptOptimizer.getStyle(0));
            worker.join(3000);
            assertEquals("Chat 流式 ✨", answer);
            assertEquals(null, failure.get());
            assertTrue(request.get().startsWith("POST /v1/chat/completions HTTP/1.1"));
            assertTrue(request.get().contains("\"stream\":true"));
            assertTrue(request.get().toLowerCase().contains("accept: text/event-stream"));
        }
    }

    @Test public void decodesUtf8AcrossOneByteHttpChunks() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            AtomicReference<String> request = new AtomicReference<>("");
            AtomicReference<Throwable> failure = new AtomicReference<>();
            String body = "\uFEFF: 心跳\r\n\r\n"
                + "data: {\"choices\":[{\"delta\":{\"content\":\"逐字节中文 ✨\"}}]}\r\n\r\n"
                + "data: [DONE]\r\n\r\n";
            Thread worker = new Thread(() -> serveOneFragmented(server, request, failure, body));
            worker.start();
            ApiProfile profile = profile("http://127.0.0.1:" + server.getLocalPort() + "/v1", "utf8-stream", 0.5f, 128);
            String answer = OpenAiCompatibleClient.generate(profile, "", "跨字节测试",
                PromptOptimizer.getScenario(0), PromptOptimizer.getStyle(0));
            worker.join(3000);
            assertEquals("逐字节中文 ✨", answer);
            assertEquals(null, failure.get());
        }
    }

    @Test public void enforcesResponseLimitBeforeAnOversizedSseLineCompletes() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            AtomicReference<String> request = new AtomicReference<>("");
            AtomicReference<Throwable> failure = new AtomicReference<>();
            String body = ":" + "x".repeat(OpenAiCompatibleClient.MAX_RESPONSE_BYTES + 64);
            Thread worker = new Thread(() -> serveOne(server, request, failure, 200, body));
            worker.start();
            ApiProfile profile = profile("http://127.0.0.1:" + server.getLocalPort() + "/v1", "oversized-stream", 0.5f, 128);
            try {
                OpenAiCompatibleClient.generate(profile, "", "测试 SSE 响应字节上限",
                    PromptOptimizer.getScenario(0), PromptOptimizer.getStyle(0));
                fail("An oversized unterminated SSE line must be rejected");
            } catch (IOException expected) {
                assertTrue(expected.getMessage(), expected.getMessage().contains("响应过大"));
            }
            worker.join(5000);
            assertEquals(null, failure.get());
        }
    }

    @Test public void returnsOnTerminalEventBeforeServerClosesTheStream() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            AtomicReference<String> request = new AtomicReference<>("");
            AtomicReference<Throwable> failure = new AtomicReference<>();
            Thread worker = new Thread(() -> serveOneHoldingOpen(server, request, failure,
                "data: {\"choices\":[{\"delta\":{\"content\":\"先于 EOF 返回\"},\"finish_reason\":\"stop\"}]}\n\n", 2200));
            worker.start();
            ApiProfile profile = profile("http://127.0.0.1:" + server.getLocalPort() + "/v1", "stream-chat", 0.5f, 512);
            long started = System.nanoTime();
            String answer = OpenAiCompatibleClient.generate(profile, "", "提前完成测试",
                PromptOptimizer.getScenario(0), PromptOptimizer.getStyle(0));
            long elapsedMs = (System.nanoTime() - started) / 1_000_000L;
            assertEquals("先于 EOF 返回", answer);
            assertTrue("Should return on finish_reason without waiting for close; took " + elapsedMs + "ms", elapsedMs < 1500);
            worker.join(4000);
            assertEquals(null, failure.get());
        }
    }

    @Test public void cancelsAnOpenSseRequestPromptly() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            AtomicReference<String> request = new AtomicReference<>("");
            AtomicReference<Throwable> serverFailure = new AtomicReference<>();
            AtomicReference<IOException> clientFailure = new AtomicReference<>();
            Thread serverThread = new Thread(() -> serveOneHoldingOpen(server, request, serverFailure,
                "data: {\"choices\":[{\"delta\":{\"content\":\"尚未完成\"}}]}\n\n", 2600));
            serverThread.start();
            ApiProfile profile = profile("http://127.0.0.1:" + server.getLocalPort() + "/v1", "cancel-test", 0.5f, 128);
            OpenAiCompatibleClient.Call call = new OpenAiCompatibleClient.Call();
            Thread clientThread = new Thread(() -> {
                try {
                    OpenAiCompatibleClient.generate(profile, "", "取消流式请求",
                        PromptOptimizer.getScenario(0), PromptOptimizer.getStyle(0), call);
                } catch (IOException exception) {
                    clientFailure.set(exception);
                }
            });
            clientThread.start();
            long deadline = System.nanoTime() + 2_000_000_000L;
            while (request.get().isEmpty() && System.nanoTime() < deadline) Thread.sleep(10);
            assertFalse("The test server should receive the request", request.get().isEmpty());
            Thread.sleep(100);
            long cancelStarted = System.nanoTime();
            call.cancel();
            long cancelElapsedMs = (System.nanoTime() - cancelStarted) / 1_000_000L;
            assertTrue("Cancellation signal should return promptly; took " + cancelElapsedMs + "ms", cancelElapsedMs < 500);
            clientThread.join(4000);
            assertFalse("Cancelled request should finish after its open response is released", clientThread.isAlive());
            assertTrue("Cancellation should be surfaced", clientFailure.get() != null
                && clientFailure.get().getMessage().contains("请求已取消"));
            serverThread.join(4000);
            assertEquals(null, serverFailure.get());
        }
    }

    @Test public void redactsExactApiKeyFromSuccessfulModelText() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            AtomicReference<String> request = new AtomicReference<>("");
            AtomicReference<Throwable> failure = new AtomicReference<>();
            String token = "private-fixture-token-123456";
            Thread worker = new Thread(() -> serveOne(server, request, failure, 200,
                "{\"choices\":[{\"message\":{\"content\":\"echo " + token + "\"}}]}"));
            worker.start();
            ApiProfile profile = profile("http://127.0.0.1:" + server.getLocalPort() + "/v1", "redaction-test", 0.5f, 128);
            String answer = OpenAiCompatibleClient.generate(profile, token, "检查成功文本脱敏",
                PromptOptimizer.getScenario(0), PromptOptimizer.getStyle(0));
            worker.join(3000);
            assertEquals("echo [隐藏]", answer);
            assertFalse(answer.contains(token));
            assertEquals(null, failure.get());
        }
    }

    @Test public void sendsRealResponsesRequestOverHttp() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            AtomicReference<String> request = new AtomicReference<>("");
            AtomicReference<Throwable> failure = new AtomicReference<>();
            Thread worker = new Thread(() -> serveOne(server, request, failure, 200,
                "event: response.output_text.delta\ndata: {\"delta\":\"Responses 接口已完成 ✨\"}\n\n"
                    + "event: response.completed\ndata: {\"response\":{\"output_text\":\"Responses 接口已完成 ✨\"}}\n\n"));
            worker.start();
            ApiProfile profile = new ApiProfile(ApiProfile.PROVIDER_CUSTOM,
                "http://127.0.0.1:" + server.getLocalPort() + "/v1", "responses-test", 0.5f, 1024,
                ApiProfile.PROTOCOL_RESPONSES);
            String token = "responses-fixture-token";
            String answer = OpenAiCompatibleClient.generate(profile, token, "原始想法",
                PromptOptimizer.getScenario(0), PromptOptimizer.getStyle(0));
            worker.join(3000);
            assertEquals("Responses 接口已完成 ✨", answer);
            assertEquals(null, failure.get());
            assertTrue(request.get().startsWith("POST /v1/responses HTTP/1.1"));
            assertTrue(request.get().toLowerCase().contains("authorization: bearer " + token));
            assertTrue(request.get().contains("\"max_output_tokens\":1024"));
            assertTrue(request.get().contains("\"input\":\"原始想法\""));
            assertTrue(request.get().contains("\"stream\":true"));
            assertTrue(request.get().toLowerCase().contains("accept: text/event-stream"));
        }
    }

    @Test public void parsesAndValidatesModelsCatalogue() throws Exception {
        JSONArray data = new JSONArray();
        data.put(" zeta ");
        data.put(new JSONObject().put("id", "Alpha"));
        data.put(new JSONObject().put("id", "Alpha"));
        data.put(new JSONObject().put("model", "beta"));
        data.put("");
        data.put("bad\nmodel");
        data.put(42);
        assertEquals(Arrays.asList("Alpha", "beta", "zeta"),
            OpenAiCompatibleClient.parseModels(new JSONObject().put("data", data).toString()));
        assertEquals(Arrays.asList("fallback-model"),
            OpenAiCompatibleClient.parseModels("{\"models\":[\"fallback-model\"]}"));
        assertContainsModelsFailure("{\"object\":\"list\"}", "模型目录格式不兼容");
        assertContainsModelsFailure("{\"data\":[\" \",17]}", "没有返回可用模型");
        assertContainsModelsFailure("{\"error\":{\"message\":\"denied\"}}", "模型目录返回错误");
    }

    @Test public void getsModelsWithBearerAuthorization() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            AtomicReference<String> request = new AtomicReference<>("");
            AtomicReference<Throwable> failure = new AtomicReference<>();
            Thread worker = new Thread(() -> serveOne(server, request, failure, 200,
                "{\"object\":\"list\",\"data\":[{\"id\":\"model-b\"},{\"id\":\"model-a\"}]}"));
            worker.start();
            String token = "models-fixture-token";
            ApiProfile profile = new ApiProfile(ApiProfile.PROVIDER_CUSTOM,
                "http://127.0.0.1:" + server.getLocalPort() + "/v1", "placeholder", 0.7f, 128);
            assertEquals(Arrays.asList("model-a", "model-b"),
                OpenAiCompatibleClient.fetchModels(profile, token, new OpenAiCompatibleClient.Call()));
            worker.join(3000);
            assertEquals(null, failure.get());
            assertTrue(request.get().startsWith("GET /v1/models HTTP/1.1"));
            assertTrue(request.get().toLowerCase().contains("authorization: bearer " + token));
        }
    }

    @Test public void fetchesLocalModelsWithoutAddingAnAuthorizationHeader() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            AtomicReference<String> request = new AtomicReference<>("");
            AtomicReference<Throwable> failure = new AtomicReference<>();
            Thread worker = new Thread(() -> serveOne(server, request, failure, 200,
                "{\"data\":[\"qwen-local\"]}"));
            worker.start();
            ApiProfile profile = new ApiProfile(ApiProfile.PROVIDER_CUSTOM,
                "http://127.0.0.1:" + server.getLocalPort() + "/v1", "placeholder", 0.7f, 128);
            assertEquals(Arrays.asList("qwen-local"),
                OpenAiCompatibleClient.fetchModels(profile, "", new OpenAiCompatibleClient.Call()));
            worker.join(3000);
            assertEquals(null, failure.get());
            assertTrue(request.get().startsWith("GET /v1/models HTTP/1.1"));
            assertFalse(request.get().toLowerCase().contains("authorization:"));
        }
    }

    @Test public void reportsHelpfulAuthenticationErrorsWithoutLeakingSecret() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            AtomicReference<String> request = new AtomicReference<>("");
            AtomicReference<Throwable> serverFailure = new AtomicReference<>();
            String token = "private-fixture-token-123456";
            Thread worker = new Thread(() -> serveOne(server, request, serverFailure, 401,
                "{\"error\":{\"message\":\"invalid " + token + "\"}}"));
            worker.start();

            try {
                OpenAiCompatibleClient.generate(profile("http://127.0.0.1:" + server.getLocalPort() + "/v1",
                    "model", 0.7f, 128), token, "校验密钥", PromptOptimizer.getScenario(0), PromptOptimizer.getStyle(0));
                fail("Invalid API key should return a friendly HTTP error");
            } catch (IOException expected) {
                assertTrue(expected.getMessage(), expected.getMessage().contains("无效或无权访问"));
                assertFalse(expected.getMessage().contains(token));
            }
            worker.join(3000);
            assertEquals(null, serverFailure.get());
            assertTrue(request.get().contains("Authorization: Bearer " + token));
        }
    }

    @Test public void redactsTokensFromSuccessStatusErrorPayloads() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            AtomicReference<String> request = new AtomicReference<>("");
            AtomicReference<Throwable> serverFailure = new AtomicReference<>();
            String token = "200-mock-private-token-123456";
            Thread worker = new Thread(() -> serveOne(server, request, serverFailure, 200,
                "{\"error\":{\"message\":\"rate-limit detail " + token + "\"}}"));
            worker.start();
            try {
                OpenAiCompatibleClient.generate(profile("http://127.0.0.1:" + server.getLocalPort() + "/v1",
                    "model", 0.7f, 128), token, "测试错误脱敏", PromptOptimizer.getScenario(0), PromptOptimizer.getStyle(0));
                fail("HTTP 200 error object should be rejected");
            } catch (IOException expected) {
                assertTrue(expected.getMessage(), expected.getMessage().contains("rate-limit detail"));
                assertFalse("Error text must redact the exact API token", expected.getMessage().contains(token));
            }
            worker.join(3000);
            assertEquals(null, serverFailure.get());
        }
    }

    @Test public void preservesOriginalInputForAiAndLegacyLocalHistory() {
        String raw = "用 AI 分析我的产品评论";
        OptimizedPrompt remote = new OptimizedPrompt("数据分析", "分析决策", "优美的提示词", 10L, raw);
        assertEquals(raw, remote.getOriginalInput());
        String local = PromptOptimizer.optimize(raw, 4, 2).getContent();
        assertEquals(raw, PromptOptimizer.extractOriginal(local));
        assertEquals("此前保存的旧格式", PromptOptimizer.extractOriginal("此前保存的旧格式"));
    }

    private static ApiProfile profile(String url, String model, float temperature, int maxTokens) {
        return profile(url, model, temperature, maxTokens, ApiProfile.PROTOCOL_CHAT_COMPLETIONS);
    }

    private static ApiProfile profile(String url, String model, float temperature, int maxTokens, String protocol) {
        return new ApiProfile(ApiProfile.providerFor(url), url, model, temperature, maxTokens, protocol);
    }

    private static void assertInvalid(Runnable operation) {
        try {
            operation.run();
        } catch (IllegalArgumentException expected) {
            return;
        }
        fail("Expected invalid API configuration to throw IllegalArgumentException");
    }

    private static void assertContainsFailure(String json, String expected) {
        try {
            OpenAiCompatibleClient.parseCompletion(json);
            fail("Expected the response to fail parsing");
        } catch (IOException exception) {
            assertTrue(exception.getMessage(), exception.getMessage().contains(expected));
        }
    }

    private static void assertContainsResponseFailure(String json, String expected) {
        try {
            OpenAiCompatibleClient.parseResponse(json);
            fail("Expected the Responses payload to fail parsing");
        } catch (IOException exception) {
            assertTrue(exception.getMessage(), exception.getMessage().contains(expected));
        }
    }

    private static void assertContainsModelsFailure(String json, String expected) {
        try {
            OpenAiCompatibleClient.parseModels(json);
            fail("Expected the models payload to fail parsing");
        } catch (IOException exception) {
            assertTrue(exception.getMessage(), exception.getMessage().contains(expected));
        }
    }

    private static void serveOne(ServerSocket server, AtomicReference<String> request,
                                  AtomicReference<Throwable> failure, int code, String body) {
        serveOne(server, request, failure, code, body, 0, false);
    }

    private static void serveOneHoldingOpen(ServerSocket server, AtomicReference<String> request,
                                            AtomicReference<Throwable> failure, String body, long holdOpenMillis) {
        serveOne(server, request, failure, 200, body, holdOpenMillis, false);
    }

    private static void serveOneFragmented(ServerSocket server, AtomicReference<String> request,
                                           AtomicReference<Throwable> failure, String body) {
        serveOne(server, request, failure, 200, body, 0, true);
    }

    private static void serveOne(ServerSocket server, AtomicReference<String> request,
                                 AtomicReference<Throwable> failure, int code, String body,
                                 long holdOpenMillis, boolean fragmentBytes) {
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
                if (line.toLowerCase().startsWith("content-length:")) length = Integer.parseInt(line.substring(line.indexOf(':') + 1).trim());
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
            String reason = code >= 400 ? "Error" : "OK";
            String contentType = body.startsWith("data:") || body.startsWith("event:")
                ? "text/event-stream; charset=utf-8" : "application/json; charset=utf-8";
            if (holdOpenMillis > 0) {
                output.write(("HTTP/1.1 " + code + " " + reason + "\r\n"
                    + "Content-Type: " + contentType + "\r\n"
                    + "Transfer-Encoding: chunked\r\n"
                    + "Connection: keep-alive\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                output.write((Integer.toHexString(bytes.length) + "\r\n").getBytes(StandardCharsets.US_ASCII));
                output.write(bytes);
                output.write("\r\n".getBytes(StandardCharsets.US_ASCII));
                output.flush();
                Thread.sleep(holdOpenMillis);
                try { output.write("0\r\n\r\n".getBytes(StandardCharsets.US_ASCII)); output.flush(); }
                catch (IOException closedByEarlyClient) { /* Expected when terminal SSE ends the request early. */ }
            } else if (fragmentBytes) {
                output.write(("HTTP/1.1 " + code + " " + reason + "\r\n"
                    + "Content-Type: " + contentType + "\r\n"
                    + "Transfer-Encoding: chunked\r\n"
                    + "Connection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                for (byte value : bytes) {
                    output.write("1\r\n".getBytes(StandardCharsets.US_ASCII));
                    output.write(value & 0xFF);
                    output.write("\r\n".getBytes(StandardCharsets.US_ASCII));
                    output.flush();
                }
                output.write("0\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                output.flush();
            } else {
                output.write(("HTTP/1.1 " + code + " " + reason + "\r\n"
                    + "Content-Type: " + contentType + "\r\n"
                    + "Content-Length: " + bytes.length + "\r\n"
                    + "Connection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                output.write(bytes);
                output.flush();
            }
        } catch (Throwable throwable) {
            failure.set(throwable);
        }
    }
}
