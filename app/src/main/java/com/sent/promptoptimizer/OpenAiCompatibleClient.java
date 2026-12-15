package com.sent.promptoptimizer;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;

/** Synchronous OpenAI-compatible client; always call on a background executor. */
public final class OpenAiCompatibleClient {
    public static final int CONNECT_TIMEOUT_MS = 12000;
    public static final int READ_TIMEOUT_MS = 60000;
    public static final int MAX_RESPONSE_BYTES = 1024 * 1024;
    private static final int MAX_MODELS = 5000;
    private static final long MAX_STREAM_DURATION_MS = 300000;

    private static final class ProtocolIOException extends IOException {
        ProtocolIOException(String message) { super(message); }
    }

    private static final class SseLineReader {
        private final InputStream source;
        private final ByteArrayOutputStream line = new ByteArrayOutputStream();
        private final int maxBytes;
        private long bytesRead;
        private boolean skipLineFeed;

        SseLineReader(InputStream source, int maxBytes) {
            this.source = source;
            this.maxBytes = maxBytes;
        }

        String readLine(Call call, long startedNanos) throws IOException {
            while (true) {
                if (call.isCancelled()) throw new IOException("请求已取消。");
                if ((System.nanoTime() - startedNanos) / 1_000_000L >= MAX_STREAM_DURATION_MS) {
                    throw new ProtocolIOException("模型生成超过 5 分钟，请稍后重试或调整输出限制。");
                }
                final int value;
                try {
                    value = source.read();
                } catch (java.net.SocketTimeoutException timeout) {
                    if (call.isCancelled()) throw new IOException("请求已取消。");
                    continue;
                }
                if (value < 0) return null;
                if (++bytesRead > maxBytes) {
                    throw new ProtocolIOException("API 响应过大，请检查接口返回内容。");
                }
                if (skipLineFeed) {
                    skipLineFeed = false;
                    if (value == '\n') continue;
                }
                if (value == '\r') {
                    skipLineFeed = true;
                    return takeLine();
                }
                if (value == '\n') return takeLine();
                line.write(value);
            }
        }

        private String takeLine() {
            String value = new String(line.toByteArray(), StandardCharsets.UTF_8);
            line.reset();
            return value;
        }
    }

    private static final class SseParser {
        private final boolean responses;
        private final StringBuilder eventData = new StringBuilder();
        private final StringBuilder answer = new StringBuilder();
        private boolean hasData;
        private boolean completed;
        private String eventType = "";
        private String fallbackText = "";

        SseParser(boolean responses) { this.responses = responses; }

        void acceptLine(String line) throws IOException {
            if (line.isEmpty()) {
                dispatchEvent();
                return;
            }
            if (line.charAt(0) == ':') return;
            int separator = line.indexOf(':');
            String field = separator < 0 ? line : line.substring(0, separator);
            String value = separator < 0 ? "" : line.substring(separator + 1);
            if (value.startsWith(" ")) value = value.substring(1);
            if ("data".equals(field)) {
                if (hasData) eventData.append('\n');
                eventData.append(value);
                hasData = true;
            } else if ("event".equals(field)) {
                eventType = value;
            }
        }

        boolean isCompleted() { return completed; }

        String result() throws IOException {
            if (!completed) throw new ProtocolIOException("流式响应在完成标记前中断，请重试。");
            String text = answer.length() > 0 ? answer.toString().trim() : fallbackText.trim();
            if (text.isEmpty()) {
                throw new ProtocolIOException(responses
                    ? "Responses 流没有返回文本内容，请确认模型支持文本输出。"
                    : "流式 API 没有返回答案，请检查模型名称和接口兼容性。");
            }
            return text;
        }

        private void dispatchEvent() throws IOException {
            if (!hasData) {
                eventType = "";
                return;
            }
            String type = eventType;
            String data = eventData.toString();
            eventType = "";
            eventData.setLength(0);
            hasData = false;
            if (completed) return;
            if ("[DONE]".equals(data.trim())) {
                if (!responses) completed = true;
                return;
            }
            final JSONObject root;
            try {
                root = new JSONObject(data);
            } catch (JSONException exception) {
                throw new ProtocolIOException("API 流返回了无效的事件数据。");
            }
            if (responses) processResponseEvent(type, root);
            else processCompletionEvent(type, root);
        }

        private void processCompletionEvent(String type, JSONObject root) throws IOException {
            JSONObject error = root.optJSONObject("error");
            if (error != null || "error".equals(type)) {
                String message = error == null ? root.optString("message", "请检查模型配置。")
                    : error.optString("message", "请检查模型配置。");
                throw new ProtocolIOException("模型接口返回错误：" + safeDetail(message));
            }
            JSONArray choices = root.optJSONArray("choices");
            if (choices == null || choices.length() == 0) return;
            JSONObject choice = choices.optJSONObject(0);
            if (choice == null) return;
            JSONObject delta = choice.optJSONObject("delta");
            Object content = delta == null ? null : delta.opt("content");
            if (content == null) {
                JSONObject message = choice.optJSONObject("message");
                content = message == null ? choice.opt("text") : message.opt("content");
            }
            if (content == null && delta != null) content = delta.opt("refusal");
            answer.append(readTextContent(content));

            String finishReason = choice.isNull("finish_reason") ? "" : choice.optString("finish_reason", "");
            if (finishReason.isEmpty()) return;
            if ("length".equals(finishReason)) {
                throw new ProtocolIOException("模型输出达到长度上限，结果可能不完整，请提高最大输出 tokens 后重试。");
            }
            if ("content_filter".equals(finishReason)) {
                throw new ProtocolIOException("模型输出被内容过滤器拦截。");
            }
            completed = true;
        }

        private void processResponseEvent(String eventName, JSONObject root) throws IOException {
            String type = root.optString("type", eventName);
            JSONObject response = root.optJSONObject("response");
            JSONObject error = root.optJSONObject("error");
            if (error == null && response != null) error = response.optJSONObject("error");
            if (error != null || "error".equals(type) || "response.failed".equals(type)) {
                String detail = error == null ? root.optString("message", "请检查模型配置。")
                    : error.optString("message", "请检查模型配置。");
                throw new ProtocolIOException("Responses 接口返回错误：" + safeDetail(detail));
            }
            if ("response.incomplete".equals(type)) {
                JSONObject details = response == null ? root.optJSONObject("incomplete_details")
                    : response.optJSONObject("incomplete_details");
                String reason = details == null ? "" : details.optString("reason", "");
                if (reason.isEmpty() && response != null) {
                    JSONObject statusDetails = response.optJSONObject("status_details");
                    if (statusDetails != null) reason = statusDetails.optString("reason", "");
                }
                String suffix = reason.isEmpty() ? "" : "（" + safeDetail(reason) + "）";
                throw new ProtocolIOException("Responses 返回不完整结果" + suffix + "，请调整输出限制后重试。");
            }
            if ("response.output_text.delta".equals(type)) {
                answer.append(root.optString("delta", ""));
            } else if ("response.output_text.done".equals(type)) {
                if (answer.length() == 0) fallbackText = root.optString("text", "");
            } else if ("response.completed".equals(type)) {
                if (answer.length() == 0 && response != null) {
                    try { fallbackText = parseResponse(response.toString()); }
                    catch (IOException ignored) { /* Completed events may carry deltas only. */ }
                }
                completed = true;
            } else if (answer.length() == 0 && root.has("output_text")) {
                fallbackText = root.optString("output_text", "");
            }
        }
    }

    private OpenAiCompatibleClient() {}

    /** One cancellable HTTP request, shared by generation and model discovery. */
    public static final class Call {
        private volatile boolean cancelled;
        private volatile HttpURLConnection connection;
        public void cancel() {
            cancelled = true;
            HttpURLConnection current = connection;
            if (current != null) {
                Thread closer = new Thread(current::disconnect, "api-request-cancel");
                closer.setDaemon(true);
                closer.start();
            }
        }
        public boolean isCancelled() { return cancelled; }
    }

    public static String generate(ApiProfile profile, String token, String original,
                                  PromptOptimizer.Scenario scenario, PromptOptimizer.Style style)
        throws IOException {
        return generate(profile, token, original, scenario, style, new Call());
    }

    public static String generate(ApiProfile profile, String token, String original,
                                  PromptOptimizer.Scenario scenario, PromptOptimizer.Style style, Call call)
        throws IOException {
        String task = PromptOptimizer.normalize(original);
        if (task.isEmpty()) throw new IllegalArgumentException("先写下你想优化的内容。");
        String secret = validateSecret(token);
        String payload = buildRequestBody(profile, buildSystemMessage(scenario, style), task);
        try {
            return redactSecret(executeGeneration(profile.getEndpointUrl(), secret, payload, call,
                profile.usesResponsesProtocol()), secret);
        } catch (IOException exception) {
            throw new IOException(redactSecret(exception.getMessage(), secret));
        }
    }

    /** Reads the provider's standard GET /models catalogue using the supplied profile URL and key. */
    public static List<String> fetchModels(ApiProfile profile, String token, Call call) throws IOException {
        String secret = validateSecret(token);
        String response = execute("GET", profile.getModelsUrl(), secret, null, call);
        return parseModels(response);
    }

    private static String validateSecret(String token) {
        String secret = token == null ? "" : token.trim();
        if (secret.indexOf('\n') >= 0 || secret.indexOf('\r') >= 0) {
            throw new IllegalArgumentException("API 密钥含有换行，请检查输入。");
        }
        return secret;
    }

    private static String execute(String method, String endpoint, String secret, String payload, Call call)
        throws IOException {
        HttpURLConnection connection = null;
        int status;
        String response;
        try {
            if (call.isCancelled()) throw new IOException("请求已取消。");
            connection = (HttpURLConnection) new URL(endpoint).openConnection();
            call.connection = connection;
            if (call.isCancelled()) throw new IOException("请求已取消。");
            connection.setRequestMethod(method);
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setRequestProperty("Accept", payload == null ? "application/json" : "text/event-stream");
            if (!secret.isEmpty()) connection.setRequestProperty("Authorization", "Bearer " + secret);
            if (payload != null) {
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                byte[] request = payload.getBytes(StandardCharsets.UTF_8);
                connection.setFixedLengthStreamingMode(request.length);
                try (java.io.OutputStream output = connection.getOutputStream()) {
                    output.write(request);
                }
            }
            status = connection.getResponseCode();
            InputStream stream = status >= 200 && status < 300
                ? connection.getInputStream() : connection.getErrorStream();
            response = stream == null ? "" : readBounded(stream, MAX_RESPONSE_BYTES);
        } catch (java.net.SocketTimeoutException exception) {
            if (call.isCancelled()) throw new IOException("请求已取消。");
            throw new IOException("连接或模型响应超时，请稍后重试。");
        } catch (javax.net.ssl.SSLException exception) {
            throw new IOException("HTTPS 证书校验失败，请检查服务域名与证书。");
        } catch (IOException exception) {
            if (call.isCancelled()) throw new IOException("请求已取消。");
            if (exception.getMessage() != null && exception.getMessage().contains("响应过大")) throw exception;
            throw new IOException("连接失败，请检查网络、API 地址与服务状态。");
        } finally {
            if (connection != null) connection.disconnect();
            call.connection = null;
        }
        if (call.isCancelled()) throw new IOException("请求已取消。");
        if (status < 200 || status >= 300) {
            String safe = secret.isEmpty() ? response : response.replace(secret, "[隐藏]");
            throw httpError(status, safe);
        }
        String safe = secret.isEmpty() || !response.contains("\"error\"")
            ? response : response.replace(secret, "[隐藏]");
        return safe;
    }

    private static String executeGeneration(String endpoint, String secret, String payload, Call call,
                                             boolean responsesProtocol) throws IOException {
        HttpURLConnection connection = null;
        InputStream stream = null;
        int status;
        String errorBody = "";
        try {
            if (call.isCancelled()) throw new IOException("请求已取消。");
            connection = (HttpURLConnection) new URL(endpoint).openConnection();
            call.connection = connection;
            if (call.isCancelled()) throw new IOException("请求已取消。");
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setRequestProperty("Accept", "text/event-stream, application/json");
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            if (!secret.isEmpty()) connection.setRequestProperty("Authorization", "Bearer " + secret);
            byte[] request = payload.getBytes(StandardCharsets.UTF_8);
            connection.setDoOutput(true);
            connection.setFixedLengthStreamingMode(request.length);
            try (java.io.OutputStream output = connection.getOutputStream()) {
                output.write(request);
            }
            status = connection.getResponseCode();
            stream = status >= 200 && status < 300
                ? connection.getInputStream() : connection.getErrorStream();
            if (status < 200 || status >= 300) {
                errorBody = stream == null ? "" : readBoundedRetrying(stream, MAX_RESPONSE_BYTES, call);
                stream = null;
            }
        } catch (java.net.SocketTimeoutException exception) {
            closeQuietly(stream);
            disconnect(connection, call);
            if (call.isCancelled()) throw new IOException("请求已取消。");
            throw new IOException("连接或模型响应超时，请稍后重试。");
        } catch (javax.net.ssl.SSLException exception) {
            closeQuietly(stream);
            disconnect(connection, call);
            if (call.isCancelled()) throw new IOException("请求已取消。");
            throw new IOException("HTTPS 证书校验失败，请检查服务域名与证书。");
        } catch (IOException exception) {
            closeQuietly(stream);
            disconnect(connection, call);
            if (call.isCancelled()) throw new IOException("请求已取消。");
            if (exception.getMessage() != null && exception.getMessage().contains("响应过大")) throw exception;
            throw new IOException("连接失败，请检查网络、API 地址与服务状态。");
        }

        if (call.isCancelled()) {
            closeQuietly(stream);
            disconnect(connection, call);
            throw new IOException("请求已取消。");
        }
        if (status < 200 || status >= 300) {
            disconnect(connection, call);
            throw httpError(status, redactSecret(errorBody, secret));
        }

        try {
            String result = readGenerationResponse(stream, connection.getContentType(), responsesProtocol, call);
            if (call.isCancelled()) throw new IOException("请求已取消。");
            return result;
        } catch (java.net.SocketTimeoutException exception) {
            if (call.isCancelled()) throw new IOException("请求已取消。");
            throw new IOException("连接或模型响应超时，请稍后重试。");
        } catch (javax.net.ssl.SSLException exception) {
            if (call.isCancelled()) throw new IOException("请求已取消。");
            throw new IOException("HTTPS 证书校验失败，请检查服务域名与证书。");
        } catch (IOException exception) {
            if (call.isCancelled()) throw new IOException("请求已取消。");
            if (exception instanceof ProtocolIOException
                || (exception.getMessage() != null && exception.getMessage().contains("响应过大"))) {
                throw exception;
            }
            throw new IOException("模型流连接中断，请重试。");
        } finally {
            closeQuietly(stream);
            disconnect(connection, call);
        }
    }

    private static String readGenerationResponse(InputStream stream, String contentType,
                                                boolean responsesProtocol, Call call) throws IOException {
        if (stream == null) throw new ProtocolIOException("模型接口没有返回响应内容。");
        BufferedInputStream buffered = new BufferedInputStream(stream, 4096);
        if (looksLikeSse(contentType, buffered, call)) {
            return readSseStream(buffered, responsesProtocol, call);
        }
        String body = readBoundedRetrying(buffered, MAX_RESPONSE_BYTES, call);
        try {
            return responsesProtocol ? parseResponseStream(body) : parseCompletionStream(body);
        } catch (IOException exception) {
            throw new ProtocolIOException(exception.getMessage());
        }
    }

    private static int readPolling(InputStream stream, Call call, long startedNanos) throws IOException {
        while (true) {
            if (call.isCancelled()) throw new IOException("请求已取消。");
            if ((System.nanoTime() - startedNanos) / 1_000_000L >= MAX_STREAM_DURATION_MS) {
                throw new ProtocolIOException("模型响应超过 5 分钟，请稍后重试。");
            }
            try {
                return stream.read();
            } catch (java.net.SocketTimeoutException timeout) {
                if (call.isCancelled()) throw new IOException("请求已取消。");
            }
        }
    }

    private static boolean looksLikeSse(String contentType, BufferedInputStream stream, Call call) throws IOException {
        boolean eventStreamHeader = contentType != null && contentType.toLowerCase(java.util.Locale.ROOT)
            .startsWith("text/event-stream");
        if (eventStreamHeader) return true;
        long started = System.nanoTime();
        stream.mark(64);
        int first = -1;
        int consumed = 0;
        while (consumed < 64) {
            int current = readPolling(stream, call, started);
            if (current < 0) break;
            consumed++;
            if (consumed == 1 && current == 0xEF) {
                int second = readPolling(stream, call, started);
                int third = readPolling(stream, call, started);
                consumed += 2;
                if (second == 0xBB && third == 0xBF) continue;
                first = current;
                break;
            }
            if (current == ' ' || current == '\t' || current == '\r' || current == '\n') continue;
            first = current;
            break;
        }
        stream.reset();
        return first == ':' || first == 'd' || first == 'e' || first == 'i' || first == 'r';
    }

    private static String readSseStream(InputStream stream, boolean responsesProtocol, Call call) throws IOException {
        SseParser parser = new SseParser(responsesProtocol);
        long started = System.nanoTime();
        try (InputStream in = stream) {
            SseLineReader reader = new SseLineReader(in, MAX_RESPONSE_BYTES);
            String line;
            boolean firstLine = true;
            while ((line = reader.readLine(call, started)) != null) {
                if (firstLine && !line.isEmpty() && line.charAt(0) == (char) 0xFEFF) {
                    line = line.substring(1);
                }
                firstLine = false;
                parser.acceptLine(line);
                if (parser.isCompleted()) return parser.result();
            }
        }
        if (call.isCancelled()) throw new IOException("请求已取消。");
        return parser.result();
    }

    private static void closeQuietly(InputStream stream) {
        if (stream == null) return;
        try { stream.close(); } catch (IOException ignored) { }
    }

    private static void disconnect(HttpURLConnection connection, Call call) {
        if (connection != null) connection.disconnect();
        call.connection = null;
    }

    private static String redactSecret(String value, String secret) {
        if (value == null || secret == null || secret.isEmpty()) return value == null ? "" : value;
        return value.replace(secret, "[隐藏]");
    }
    public static String buildRequestBody(ApiProfile profile, String systemMessage, String userMessage) {
        try {
            if (profile.usesResponsesProtocol()) {
                return new JSONObject()
                    .put("model", profile.getModel())
                    .put("instructions", systemMessage)
                    .put("input", userMessage)
                    .put("temperature", profile.getTemperature())
                    .put("max_output_tokens", profile.getMaxTokens())
                    .put("stream", true)
                    .toString();
            }
            JSONArray messages = new JSONArray();
            messages.put(new JSONObject().put("role", "system").put("content", systemMessage));
            messages.put(new JSONObject().put("role", "user").put("content", userMessage));
            return new JSONObject()
                .put("model", profile.getModel())
                .put("temperature", profile.getTemperature())
                .put("max_tokens", profile.getMaxTokens())
                .put("stream", true)
                .put("messages", messages)
                .toString();
        } catch (JSONException exception) {
            throw new IllegalArgumentException("无法创建模型请求，请检查配置。");
        }
    }

    public static String buildSystemMessage(PromptOptimizer.Scenario scenario, PromptOptimizer.Style style) {
        return "你是一位专业的提示词工程师。请将用户提供的原始想法改写成一条高质量、清楚具体、可直接交给 AI 执行的中文提示词。"
            + "\n\n选择场景：" + scenario.name
            + "\n适合的角色：" + scenario.role
            + "\n选择的优化方式：" + style.name + "。" + style.instruction
            + "\n建议输出格式：" + scenario.format
            + "\n需要遵循的完成标准：" + joinChecks(scenario.checks, style.checks)
            + "\n保留用户原意，适度补足任务目标、背景、步骤、约束和验收标准。"
            + "只返回最终改写的提示词，不要附加寒暄、说明、分析过程或 Markdown 代码围栏。";
    }

    public static String parseCompletion(String response) throws IOException {
        try {
            JSONObject root = new JSONObject(response);
            JSONObject error = root.optJSONObject("error");
            if (error != null) throw new IOException("模型接口返回错误：" + safeDetail(error.optString("message", "请检查模型配置。")));
            JSONArray choices = root.optJSONArray("choices");
            if (choices == null || choices.length() == 0) {
                throw new IOException("模型未返回答案，请检查模型名称和 API 兼容性。");
            }
            JSONObject choice = choices.optJSONObject(0);
            JSONObject message = choice == null ? null : choice.optJSONObject("message");
            if (message == null) throw new IOException("API 返回格式不正确：缺少 choices[0].message。");
            String answer = readTextContent(message.opt("content")).trim();
            if (answer.isEmpty()) throw new IOException("模型返回了空内容，请重试或调整模型配置。");
            return answer;
        } catch (JSONException exception) {
            throw new IOException("API 返回的不是有效的 Chat Completions JSON。");
        }
    }

    public static String parseResponse(String response) throws IOException {
        try {
            JSONObject root = new JSONObject(response);
            JSONObject error = root.optJSONObject("error");
            if (error != null) throw new IOException("模型接口返回错误：" + safeDetail(error.optString("message", "请检查模型配置。")));
            String outputText = root.optString("output_text", "").trim();
            if (outputText.isEmpty()) {
                JSONArray output = root.optJSONArray("output");
                StringBuilder combined = new StringBuilder();
                if (output != null) {
                    for (int i = 0; i < output.length(); i++) {
                        JSONObject item = output.optJSONObject(i);
                        JSONArray content = item == null ? null : item.optJSONArray("content");
                        if (content == null) continue;
                        for (int j = 0; j < content.length(); j++) {
                            JSONObject block = content.optJSONObject(j);
                            if (block == null) continue;
                            String type = block.optString("type", "");
                            String text = block.optString("text", "");
                            if (("output_text".equals(type) || "text".equals(type)) && !text.isEmpty()) {
                                if (combined.length() > 0) combined.append('\n');
                                combined.append(text);
                            }
                        }
                    }
                }
                outputText = combined.toString().trim();
            }
            if (outputText.isEmpty()) throw new IOException("Responses API 未返回文本内容，请确认模型支持文本输出。");
            return outputText;
        } catch (JSONException exception) {
            throw new IOException("API 返回的不是有效的 OpenAI Responses JSON。");
        }
    }

    /** Parses either a complete Chat Completions SSE stream or legacy JSON. */
    public static String parseCompletionStream(String response) throws IOException {
        String body = removeBom(response);
        if (!hasSseFraming(body)) return parseCompletion(body);
        return parseSseBody(body, new SseParser(false));
    }

    /** Parses a complete OpenAI Responses SSE stream or a legacy JSON response. */
    public static String parseResponseStream(String response) throws IOException {
        String body = removeBom(response);
        if (!hasSseFraming(body)) return parseResponse(body);
        return parseSseBody(body, new SseParser(true));
    }

    private static String parseSseBody(String body, SseParser parser) throws IOException {
        try (BufferedReader reader = new BufferedReader(new java.io.StringReader(body))) {
            String line;
            while ((line = reader.readLine()) != null) {
                parser.acceptLine(line);
                if (parser.isCompleted()) return parser.result();
            }
        }
        return parser.result();
    }

    private static String removeBom(String value) {
        if (value == null) return "";
        return !value.isEmpty() && value.charAt(0) == (char) 0xFEFF ? value.substring(1) : value;
    }

    private static boolean hasSseFraming(String body) {
        String normalized = body.replace("\r\n", "\n").replace('\r', '\n');
        for (String line : normalized.split("\n")) {
            if (line.startsWith("data:") || line.startsWith("event:") || line.startsWith(":")) return true;
        }
        return false;
    }

    public static List<String> parseModels(String response) throws IOException {
        try {
            JSONObject root = new JSONObject(response);
            JSONObject error = root.optJSONObject("error");
            if (error != null) throw new IOException("模型目录返回错误：" + safeDetail(error.optString("message", "请检查 API 配置。")));
            JSONArray data = root.optJSONArray("data");
            if (data == null) data = root.optJSONArray("models");
            if (data == null) throw new IOException("模型目录格式不兼容：应返回 data 或 models 数组。");
            LinkedHashSet<String> unique = new LinkedHashSet<>();
            for (int i = 0; i < data.length() && unique.size() < MAX_MODELS; i++) {
                Object item = data.opt(i);
                String id = "";
                if (item instanceof String) id = (String) item;
                else if (item instanceof JSONObject) {
                    JSONObject model = (JSONObject) item;
                    id = model.optString("id", model.optString("model", model.optString("name", "")));
                }
                id = id.trim();
                if (!id.isEmpty() && id.length() <= 200 && id.indexOf('\n') < 0 && id.indexOf('\r') < 0) {
                    unique.add(id);
                }
            }
            if (unique.isEmpty()) throw new IOException("服务没有返回可用模型，请检查 API 密钥权限。");
            List<String> models = new ArrayList<>(unique);
            Collections.sort(models, String.CASE_INSENSITIVE_ORDER);
            return models;
        } catch (JSONException exception) {
            throw new IOException("API 返回的模型目录不是有效 JSON。");
        }
    }

    private static IOException httpError(int status, String response) {
        String detail = "";
        try {
            JSONObject root = new JSONObject(response);
            JSONObject error = root.optJSONObject("error");
            if (error != null) detail = safeDetail(error.optString("message", ""));
        } catch (JSONException ignored) {
            // Do not echo arbitrary server response text or credentials into the UI.
        }
        String explanation;
        switch (status) {
            case 401:
            case 403:
                explanation = "API 密钥无效或无权访问模型。";
                break;
            case 404:
                explanation = "API 路径或模型名称未找到。";
                break;
            case 408:
            case 504:
                explanation = "模型响应超时，请检查服务状态后重试。";
                break;
            case 429:
                explanation = "请求频率或可用额度已达上限，请稍后重试。";
                break;
            default:
                explanation = status >= 500
                    ? "模型服务暂时不可用，请稍后重试。"
                    : "API 请求失败（HTTP " + status + "）。";
        }
        if (!detail.isEmpty()) explanation += "\n" + detail;
        return new IOException(explanation);
    }

    private static String safeDetail(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        String value = raw.replaceAll("(?i)(bearer\\s+)[A-Za-z0-9._~+/-]+=*", "$1[隐藏]")
            .replaceAll("sk-[A-Za-z0-9_-]{8,}", "[隐藏]")
            .replaceAll("[\\r\\n\\t]+", " ")
            .trim();
        return value.length() > 220 ? value.substring(0, 220) : value;
    }

    private static String readTextContent(Object content) {
        if (content instanceof String) return (String) content;
        if (!(content instanceof JSONArray)) return "";
        StringBuilder text = new StringBuilder();
        JSONArray blocks = (JSONArray) content;
        for (int i = 0; i < blocks.length(); i++) {
            JSONObject block = blocks.optJSONObject(i);
            if (block == null) continue;
            String value = block.optString("text", "");
            if (!value.isEmpty()) {
                if (text.length() > 0) text.append('\n');
                text.append(value);
            }
        }
        return text.toString();
    }

    private static String readBoundedRetrying(InputStream stream, int limit, Call call) throws IOException {
        long started = System.nanoTime();
        try (InputStream in = stream; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            while (true) {
                if (call.isCancelled()) throw new IOException("请求已取消。");
                if ((System.nanoTime() - started) / 1_000_000L >= MAX_STREAM_DURATION_MS) {
                    throw new ProtocolIOException("模型响应超过 5 分钟，请稍后重试。");
                }
                final int read;
                try {
                    read = in.read(buffer);
                } catch (java.net.SocketTimeoutException timeout) {
                    if (call.isCancelled()) throw new IOException("请求已取消。");
                    continue;
                }
                if (read < 0) break;
                if (out.size() + read > limit) {
                    throw new ProtocolIOException("API 响应过大，请检查接口返回内容。");
                }
                out.write(buffer, 0, read);
            }
            return out.toString("UTF-8");
        }
    }

    private static String readBounded(InputStream stream, int limit) throws IOException {
        try (InputStream in = stream; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                if (out.size() + read > limit) throw new IOException("API 响应过大，请检查接口返回内容。");
                out.write(buffer, 0, read);
            }
            return out.toString("UTF-8");
        }
    }

    private static String joinChecks(Iterable<String> first, Iterable<String> second) {
        StringBuilder out = new StringBuilder();
        for (String item : first) {
            if (out.length() > 0) out.append("；");
            out.append(item);
        }
        for (String item : second) {
            if (out.length() > 0) out.append("；");
            out.append(item);
        }
        return out.toString();
    }
}
