package com.sent.promptoptimizer;

import java.net.URI;
import java.util.Locale;

/** Non-secret connection settings for an OpenAI Chat Completions-compatible API. */
public final class ApiProfile {
    public static final String PROVIDER_OPENAI = "OpenAI";
    public static final String PROVIDER_DEEPSEEK = "DeepSeek";
    public static final String PROVIDER_OPENROUTER = "OpenRouter";
    public static final String PROVIDER_OLLAMA = "Ollama / 本地模型";
    public static final String PROVIDER_CUSTOM = "自定义兼容 API";
    public static final String PROTOCOL_CHAT_COMPLETIONS = "OpenAI Chat Completions";
    public static final String PROTOCOL_RESPONSES = "OpenAI Responses";

    private final String provider;
    private final String baseUrl;
    private final String model;
    private final float temperature;
    private final int maxTokens;
    private final String protocol;

    public ApiProfile(String provider, String baseUrl, String model, float temperature, int maxTokens) {
        this(provider, baseUrl, model, temperature, maxTokens, PROTOCOL_CHAT_COMPLETIONS);
    }

    public ApiProfile(String provider, String baseUrl, String model, float temperature, int maxTokens, String protocol) {
        String name = provider == null ? PROVIDER_CUSTOM : provider.trim();
        if (name.isEmpty()) name = PROVIDER_CUSTOM;
        this.provider = name;
        this.baseUrl = normalizeBaseUrl(baseUrl);
        this.model = validateModel(model);
        this.temperature = validateTemperature(temperature);
        this.maxTokens = validateMaxTokens(maxTokens);
        this.protocol = PROTOCOL_RESPONSES.equals(protocol) ? PROTOCOL_RESPONSES : PROTOCOL_CHAT_COMPLETIONS;
    }

    public String getProvider() { return provider; }
    public String getBaseUrl() { return baseUrl; }
    public String getModel() { return model; }
    public float getTemperature() { return temperature; }
    public int getMaxTokens() { return maxTokens; }
    public String getProtocol() { return protocol; }
    public boolean usesResponsesProtocol() { return PROTOCOL_RESPONSES.equals(protocol); }

    /** Accepts a service root, an API prefix ending in /v1, or a full endpoint path. */
    public String getChatCompletionsUrl() { return endpointUrl("/chat/completions"); }
    public String getResponsesUrl() { return endpointUrl("/responses"); }
    public String getEndpointUrl() { return usesResponsesProtocol() ? getResponsesUrl() : getChatCompletionsUrl(); }
    public String getModelsUrl() { return endpointUrl("/models"); }

    private String endpointUrl(String suffix) {
        String root = apiRoot();
        String path = URI.create(root).getPath();
        if (path == null || path.isEmpty()) root += "/v1";
        return root + suffix;
    }

    private String apiRoot() {
        String root = baseUrl;
        String lower = root.toLowerCase(Locale.ROOT);
        String[] suffixes = {"/chat/completions", "/responses", "/models"};
        for (String suffix : suffixes) {
            if (lower.endsWith(suffix)) {
                root = root.substring(0, root.length() - suffix.length());
                break;
            }
        }
        return root;
    }

    public boolean usesHttps() {
        return baseUrl.regionMatches(true, 0, "https://", 0, 8);
    }

    public static String normalizeBaseUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.trim().isEmpty()) {
            throw new IllegalArgumentException("请输入 API Base URL。" );
        }
        String value = rawUrl.trim();
        while (value.endsWith("/") && value.length() > 1) value = value.substring(0, value.length() - 1);
        final URI uri;
        try {
            uri = URI.create(value);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("API 地址格式不正确，请检查 URL。" );
        }
        String scheme = uri.getScheme();
        if (scheme == null || !(scheme.equalsIgnoreCase("https") || scheme.equalsIgnoreCase("http"))) {
            throw new IllegalArgumentException("API 地址需以 https:// 或 http:// 开头。" );
        }
        if (uri.getHost() == null || uri.getHost().isEmpty() || uri.getPort() > 65535) {
            throw new IllegalArgumentException("API 地址中的主机名或端口无效。" );
        }
        if (uri.getUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null
            || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0 || value.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("请将鉴权信息填写在 API 密钥栏，并移除 URL 查询参数。" );
        }
        return value;
    }

    public static String validateModel(String rawModel) {
        if (rawModel == null || rawModel.trim().isEmpty()) {
            throw new IllegalArgumentException("请填写模型名称，例如 gpt-4o-mini。" );
        }
        if (rawModel.length() > 200 || rawModel.indexOf('\n') >= 0 || rawModel.indexOf('\r') >= 0) {
            throw new IllegalArgumentException("模型名称无效。" );
        }
        String model = rawModel.trim();
        return model;
    }

    public static float validateTemperature(float value) {
        if (Float.isNaN(value) || Float.isInfinite(value) || value < 0f || value > 2f) {
            throw new IllegalArgumentException("Temperature 应设置为 0 到 2。" );
        }
        return value;
    }

    public static int validateMaxTokens(int value) {
        if (value < 32 || value > 65536) {
            throw new IllegalArgumentException("最大输出长度应设置为 32 到 65536 tokens。" );
        }
        return value;
    }

    public static String presetBaseUrl(String provider) {
        if (PROVIDER_OPENAI.equals(provider)) return "https://api.openai.com/v1";
        if (PROVIDER_DEEPSEEK.equals(provider)) return "https://api.deepseek.com/v1";
        if (PROVIDER_OPENROUTER.equals(provider)) return "https://openrouter.ai/api/v1";
        if (PROVIDER_OLLAMA.equals(provider)) return "http://10.0.2.2:11434/v1";
        return "";
    }

    public static String presetModel(String provider) {
        if (PROVIDER_OPENAI.equals(provider)) return "gpt-4o-mini";
        if (PROVIDER_DEEPSEEK.equals(provider)) return "deepseek-chat";
        if (PROVIDER_OPENROUTER.equals(provider)) return "openai/gpt-4o-mini";
        if (PROVIDER_OLLAMA.equals(provider)) return "qwen2.5:3b";
        return "";
    }

    public static String providerFor(String baseUrl) {
        if (baseUrl == null) return PROVIDER_CUSTOM;
        String value = baseUrl.replaceAll("/+$", "").toLowerCase(Locale.ROOT);
        if (value.equals("https://api.openai.com/v1")) return PROVIDER_OPENAI;
        if (value.equals("https://api.deepseek.com/v1") || value.equals("https://api.deepseek.com")) return PROVIDER_DEEPSEEK;
        if (value.equals("https://openrouter.ai/api/v1")) return PROVIDER_OPENROUTER;
        if (value.equals("http://10.0.2.2:11434/v1") || value.equals("http://localhost:11434/v1")) return PROVIDER_OLLAMA;
        return PROVIDER_CUSTOM;
    }
}
