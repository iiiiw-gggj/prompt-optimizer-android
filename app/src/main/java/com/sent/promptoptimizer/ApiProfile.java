package com.sent.promptoptimizer;

import java.net.URI;
import java.net.URLEncoder;
import java.util.Locale;
import java.util.UUID;

/** Non-secret settings for a saved model connection. */
public final class ApiProfile {
    public static final String PROVIDER_OPENAI = "OpenAI";
    public static final String PROVIDER_DEEPSEEK = "DeepSeek";
    public static final String PROVIDER_OPENROUTER = "OpenRouter";
    public static final String PROVIDER_OLLAMA = "Ollama / 本地模型";
    public static final String PROVIDER_ANTHROPIC = "Anthropic";
    public static final String PROVIDER_GEMINI = "Google Gemini";
    public static final String PROVIDER_CUSTOM = "自定义兼容 API";

    public static final String PROTOCOL_CHAT_COMPLETIONS = "OpenAI Chat Completions";
    public static final String PROTOCOL_RESPONSES = "OpenAI Responses";
    public static final String PROTOCOL_ANTHROPIC_MESSAGES = "Anthropic Messages";
    public static final String PROTOCOL_GEMINI = "Google Gemini GenerateContent";

    public static final String THINKING_AUTO = "auto";
    public static final String THINKING_LOW = "low";
    public static final String THINKING_MEDIUM = "medium";
    public static final String THINKING_HIGH = "high";
    public static final int DEFAULT_MAX_INPUT_TOKENS = 128000;
    public static final int DEFAULT_MAX_OUTPUT_TOKENS = 2048;

    private final String id;
    private final String name;
    private final String provider;
    private final String baseUrl;
    private final String model;
    private final float temperature;
    private final int maxInputTokens;
    private final int maxTokens;
    private final String thinkingStrength;
    private final String protocol;

    public ApiProfile(String provider, String baseUrl, String model, float temperature, int maxTokens) {
        this("default", "", provider, baseUrl, model, temperature,
            DEFAULT_MAX_INPUT_TOKENS, maxTokens, THINKING_AUTO, PROTOCOL_CHAT_COMPLETIONS);
    }

    public ApiProfile(String provider, String baseUrl, String model, float temperature, int maxTokens, String protocol) {
        this("default", "", provider, baseUrl, model, temperature,
            DEFAULT_MAX_INPUT_TOKENS, maxTokens, THINKING_AUTO, protocol);
    }

    public ApiProfile(String id, String name, String provider, String baseUrl, String model,
                      float temperature, int maxInputTokens, int maxTokens,
                      String thinkingStrength, String protocol) {
        this.id = validateId(id);
        this.name = validateName(name);
        String selectedProvider = provider == null ? PROVIDER_CUSTOM : provider.trim();
        this.provider = selectedProvider.isEmpty() ? PROVIDER_CUSTOM : selectedProvider;
        this.baseUrl = normalizeBaseUrl(baseUrl);
        this.model = validateModel(model);
        this.temperature = validateTemperature(temperature);
        this.maxInputTokens = validateMaxInputTokens(maxInputTokens);
        this.maxTokens = validateMaxTokens(maxTokens);
        this.thinkingStrength = validateThinkingStrength(thinkingStrength);
        this.protocol = validateProtocol(protocol);
    }

    public String getId() { return id; }
    public String getName() { return name; }
    public String getProvider() { return provider; }
    public String getBaseUrl() { return baseUrl; }
    public String getModel() { return model; }
    public float getTemperature() { return temperature; }
    public int getMaxInputTokens() { return maxInputTokens; }
    public int getMaxTokens() { return maxTokens; }
    public String getThinkingStrength() { return thinkingStrength; }
    public String getProtocol() { return protocol; }

    public boolean usesResponsesProtocol() { return PROTOCOL_RESPONSES.equals(protocol); }
    public boolean usesAnthropicProtocol() { return PROTOCOL_ANTHROPIC_MESSAGES.equals(protocol); }
    public boolean usesGeminiProtocol() { return PROTOCOL_GEMINI.equals(protocol); }

    /** Accepts a service root, a versioned API prefix, or a full common endpoint path. */
    public String getChatCompletionsUrl() { return endpointUrl("/chat/completions"); }
    public String getResponsesUrl() { return endpointUrl("/responses"); }
    public String getAnthropicMessagesUrl() { return endpointUrl("/messages"); }
    public String getEndpointUrl() {
        if (usesResponsesProtocol()) return getResponsesUrl();
        if (usesAnthropicProtocol()) return getAnthropicMessagesUrl();
        if (usesGeminiProtocol()) return geminiEndpointUrl();
        return getChatCompletionsUrl();
    }
    public String getModelsUrl() {
        if (usesGeminiProtocol()) return rootWithDefaultVersion("/v1beta") + "/models";
        return endpointUrl("/models");
    }

    private String endpointUrl(String suffix) {
        String root = apiRoot();
        String path = URI.create(root).getPath();
        if (path == null || path.isEmpty()) root += "/v1";
        if (usesAnthropicProtocol() && !root.toLowerCase(Locale.ROOT).endsWith("/v1")) {
            root += "/v1";
        }
        return root + suffix;
    }

    private String geminiEndpointUrl() {
        String modelId = model.startsWith("models/") ? model.substring("models/".length()) : model;
        String encoded;
        try {
            encoded = URLEncoder.encode(modelId, "UTF-8").replace("+", "%20");
        } catch (java.io.UnsupportedEncodingException impossible) {
            throw new IllegalStateException("UTF-8 is unavailable", impossible);
        }
        return rootWithDefaultVersion("/v1beta") + "/models/" + encoded + ":streamGenerateContent?alt=sse";
    }

    private String rootWithDefaultVersion(String version) {
        String root = apiRoot();
        String path = URI.create(root).getPath();
        return path == null || path.isEmpty() ? root + version : root;
    }

    private String apiRoot() {
        String root = baseUrl;
        String lower = root.toLowerCase(Locale.ROOT);
        String[] suffixes = {"/chat/completions", "/responses", "/messages", "/models"};
        for (String suffix : suffixes) {
            if (lower.endsWith(suffix)) {
                root = root.substring(0, root.length() - suffix.length());
                break;
            }
        }
        return root;
    }

    public boolean usesHttps() { return baseUrl.regionMatches(true, 0, "https://", 0, 8); }

    /** True only for loopback and literal private/link-local IP addresses; no DNS lookup is performed. */
    public boolean isHttpHostLocalOrPrivate() {
        if (usesHttps()) return false;
        String host = URI.create(baseUrl).getHost();
        if (host == null) return false;
        if (host.startsWith("[") && host.endsWith("]")) host = host.substring(1, host.length() - 1);
        String normalized = host.toLowerCase(Locale.ROOT);
        if ("localhost".equals(normalized) || normalized.endsWith(".localhost")
            || normalized.endsWith(".local")) return true;
        if (normalized.indexOf(':') >= 0) {
            return normalized.equals("::1") || normalized.startsWith("fc")
                || normalized.startsWith("fd") || normalized.startsWith("fe8")
                || normalized.startsWith("fe9") || normalized.startsWith("fea")
                || normalized.startsWith("feb");
        }
        String[] octets = normalized.split("\\.", -1);
        if (octets.length != 4) return false;
        int[] values = new int[4];
        try {
            for (int i = 0; i < octets.length; i++) {
                if (octets[i].isEmpty() || (octets[i].length() > 1 && octets[i].charAt(0) == '+')) return false;
                values[i] = Integer.parseInt(octets[i]);
                if (values[i] < 0 || values[i] > 255) return false;
            }
        } catch (NumberFormatException invalidAddress) {
            return false;
        }
        return values[0] == 10 || values[0] == 127
            || (values[0] == 172 && values[1] >= 16 && values[1] <= 31)
            || (values[0] == 192 && values[1] == 168)
            || (values[0] == 169 && values[1] == 254);
    }

    public static String normalizeBaseUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.trim().isEmpty()) {
            throw new IllegalArgumentException("请输入 API Base URL。");
        }
        String value = rawUrl.trim();
        while (value.endsWith("/") && value.length() > 1) value = value.substring(0, value.length() - 1);
        final URI uri;
        try {
            uri = URI.create(value);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("API 地址格式不正确，请检查 URL。");
        }
        String scheme = uri.getScheme();
        if (scheme == null || !(scheme.equalsIgnoreCase("https") || scheme.equalsIgnoreCase("http"))) {
            throw new IllegalArgumentException("API 地址需以 https:// 或 http:// 开头。");
        }
        if (uri.getHost() == null || uri.getHost().isEmpty() || uri.getPort() > 65535) {
            throw new IllegalArgumentException("API 地址中的主机名或端口无效。");
        }
        if (uri.getUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null
            || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0 || value.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("请将鉴权信息填写在 API 密钥栏，并移除 URL 查询参数。");
        }
        return value;
    }

    private static String validateId(String raw) {
        String value = raw == null ? "" : raw.trim();
        if (value.isEmpty()) value = UUID.randomUUID().toString();
        if (value.length() > 80 || !value.matches("[A-Za-z0-9_-]+")) {
            throw new IllegalArgumentException("模型配置 ID 无效。");
        }
        return value;
    }

    private static String validateName(String raw) {
        String value = raw == null ? "" : raw.trim();
        if (value.length() > 80 || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0) {
            throw new IllegalArgumentException("配置名称最多 80 个字符。");
        }
        return value;
    }

    public static String validateModel(String rawModel) {
        if (rawModel == null || rawModel.trim().isEmpty()) {
            throw new IllegalArgumentException("请填写模型名称，例如 gpt-4o-mini。");
        }
        if (rawModel.length() > 200 || rawModel.indexOf('\n') >= 0 || rawModel.indexOf('\r') >= 0) {
            throw new IllegalArgumentException("模型名称无效。");
        }
        return rawModel.trim();
    }

    public static float validateTemperature(float value) {
        if (Float.isNaN(value) || Float.isInfinite(value) || value < 0f || value > 2f) {
            throw new IllegalArgumentException("Temperature 应设置为 0 到 2。");
        }
        return value;
    }

    public static int validateMaxInputTokens(int value) {
        if (value < 1024 || value > 2000000) {
            throw new IllegalArgumentException("最大输入上下文应设置为 1024 到 2000000 tokens。");
        }
        return value;
    }

    public static int validateMaxTokens(int value) {
        if (value < 32 || value > 1048576) {
            throw new IllegalArgumentException("最大输出长度应设置为 32 到 1048576 tokens。");
        }
        return value;
    }

    public static String validateThinkingStrength(String value) {
        if (THINKING_AUTO.equals(value) || THINKING_LOW.equals(value)
            || THINKING_MEDIUM.equals(value) || THINKING_HIGH.equals(value)) return value;
        return THINKING_AUTO;
    }

    public static String validateProtocol(String value) {
        if (PROTOCOL_RESPONSES.equals(value) || PROTOCOL_ANTHROPIC_MESSAGES.equals(value)
            || PROTOCOL_GEMINI.equals(value)) return value;
        return PROTOCOL_CHAT_COMPLETIONS;
    }

    public static String presetBaseUrl(String provider) {
        if (PROVIDER_OPENAI.equals(provider)) return "https://api.openai.com/v1";
        if (PROVIDER_DEEPSEEK.equals(provider)) return "https://api.deepseek.com/v1";
        if (PROVIDER_OPENROUTER.equals(provider)) return "https://openrouter.ai/api/v1";
        if (PROVIDER_OLLAMA.equals(provider)) return "http://10.0.2.2:11434/v1";
        if (PROVIDER_ANTHROPIC.equals(provider)) return "https://api.anthropic.com";
        if (PROVIDER_GEMINI.equals(provider)) return "https://generativelanguage.googleapis.com/v1beta";
        return "";
    }

    public static String presetModel(String provider) {
        if (PROVIDER_OPENAI.equals(provider)) return "gpt-4o-mini";
        if (PROVIDER_DEEPSEEK.equals(provider)) return "deepseek-chat";
        if (PROVIDER_OPENROUTER.equals(provider)) return "openai/gpt-4o-mini";
        if (PROVIDER_OLLAMA.equals(provider)) return "qwen2.5:3b";
        if (PROVIDER_ANTHROPIC.equals(provider)) return "claude-sonnet-4-5";
        if (PROVIDER_GEMINI.equals(provider)) return "gemini-2.5-flash";
        return "";
    }

    public static String providerFor(String baseUrl) {
        if (baseUrl == null) return PROVIDER_CUSTOM;
        String value = baseUrl.replaceAll("/+$", "").toLowerCase(Locale.ROOT);
        if (value.equals("https://api.openai.com/v1")) return PROVIDER_OPENAI;
        if (value.equals("https://api.deepseek.com/v1") || value.equals("https://api.deepseek.com")) return PROVIDER_DEEPSEEK;
        if (value.equals("https://openrouter.ai/api/v1")) return PROVIDER_OPENROUTER;
        if (value.equals("http://10.0.2.2:11434/v1") || value.equals("http://localhost:11434/v1")) return PROVIDER_OLLAMA;
        if (value.equals("https://api.anthropic.com") || value.equals("https://api.anthropic.com/v1")) return PROVIDER_ANTHROPIC;
        if (value.startsWith("https://generativelanguage.googleapis.com/")) return PROVIDER_GEMINI;
        return PROVIDER_CUSTOM;
    }

    @Override public String toString() {
        return name + " " + provider + " " + model;
    }
}
