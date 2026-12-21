package com.blacklabs.appmechanic;

import java.io.IOException;
import java.net.URI;
import java.net.URLConnection;
import org.json.*;

/** API keys never enter the WebView. A custom URL can only come from the native dialog. */
enum Provider {
    OPENAI("OpenAI", "https://api.openai.com/v1/responses", "gpt-5-mini"),
    DEEPSEEK("DeepSeek", "https://api.deepseek.com/chat/completions", "deepseek-chat"),
    GEMINI("Gemini", "https://generativelanguage.googleapis.com/v1beta/models/", ""),
    CLAUDE("Claude", "https://api.anthropic.com/v1/messages", ""),
    QWEN("Qwen", "https://dashscope-intl.aliyuncs.com/compatible-mode/v1/chat/completions", ""),
    ROUTER("OpenRouter", "https://openrouter.ai/api/v1/chat/completions", ""),
    CUSTOM("Compatible", "", "");

    final String label, address, defaultModel;

    Provider(String label, String address, String defaultModel) {
        this.label=label;
        this.address=address;
        this.defaultModel=defaultModel;
    }

    static Provider choose(JSONObject request) throws IOException {
        String name=request.optString("provider","OpenAI");
        for(Provider p:values()) if(p.label.equals(name)) return p;
        throw new IOException("Unknown provider.");
    }

    URI endpoint(String model, String custom) throws IOException {
        if (model.length()>160 || !model.matches("[A-Za-z0-9._:/-]+") ||
            (this==GEMINI && !model.matches("[A-Za-z0-9_-][A-Za-z0-9._-]*")))
            throw new IOException("Enter a supported model ID.");
        try {
            URI uri=URI.create(this==CUSTOM?custom:this==GEMINI?address+model+":generateContent":address);
            if ("https".equals(uri.getScheme()) && uri.getHost()!=null && uri.getRawUserInfo()==null &&
                uri.getRawQuery()==null && uri.getFragment()==null && !uri.getPath().isEmpty()) return uri;
        } catch(IllegalArgumentException ignored) {}
        throw new IOException("Provide the full HTTPS chat completions URL without credentials or query parameters.");
    }

    JSONObject payload(JSONObject base) throws JSONException {
        if (this==OPENAI) return base;
        String policy=base.getString("instructions"), input=base.getString("input");
        JSONObject data=new JSONObject().put("model",base.getString("model")).put("max_tokens",2048);
        JSONArray messages=new JSONArray();
        if (this==GEMINI) {
            return new JSONObject()
                .put("system_instruction",parts(policy))
                .put("contents",new JSONArray().put(parts(input).put("role","user")))
                .put("generationConfig",new JSONObject().put("maxOutputTokens",2048)
                    .put("responseMimeType","application/json"));
        }
        if (this==CLAUDE) data.put("system",policy);
        else {
            data.put("response_format",new JSONObject().put("type","json_object"));
            messages.put(new JSONObject().put("role","system").put("content",policy));
        }
        messages.put(new JSONObject().put("role","user").put("content",input));
        return data.put("messages",messages);
    }

    private static JSONObject parts(String text) throws JSONException {
        return new JSONObject().put("parts",new JSONArray().put(new JSONObject().put("text",text)));
    }

    void authenticate(URLConnection connection, String key) {
        if (this==CLAUDE) {
            connection.setRequestProperty("x-api-key",key);
            connection.setRequestProperty("anthropic-version","2023-06-01");
        } else if (this==GEMINI) connection.setRequestProperty("x-goog-api-key",key);
        else if (!key.isEmpty()) connection.setRequestProperty("Authorization","Bearer "+key);
    }

    String result(JSONObject response) throws Exception {
        if (this==OPENAI) return Assistant.parse(response);
        if (this==GEMINI) {
            JSONObject choice=response.getJSONArray("candidates").getJSONObject(0);
            if (!"STOP".equals(choice.optString("finishReason"))) throw new IOException("Incomplete suggestion.");
            return choice.getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text");
        }
        if (this==CLAUDE) {
            if (!"end_turn".equals(response.optString("stop_reason"))) throw new IOException("Incomplete suggestion.");
            JSONObject first=response.getJSONArray("content").getJSONObject(0);
            if (!"text".equals(first.optString("type"))) throw new IOException("Expected a text response.");
            return first.getString("text");
        }
        return Assistant.parseChat(response);
    }
}
