package com.payday.agent;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * gemini backend over the plain generateContent rest api. picked with
 * payday.agent.provider=gemini, key comes from GEMINI_API_KEY.
 *
 * gemini 3+ puts a thought signature on function call parts and rejects the next
 * request (400) if it's missing, so the model's reply goes back into the history
 * exactly as it came, never rebuilt from the parsed fields.
 */
@Component
@ConditionalOnProperty(name = "payday.agent.provider", havingValue = "gemini")
public class GeminiAgentModel implements AgentModel {

    private static final Logger log = LoggerFactory.getLogger(GeminiAgentModel.class);
    private static final String BASE = "https://generativelanguage.googleapis.com/v1beta/models/";
    private static final int MAX_TRIES = 5;

    private final String model;
    private final int maxOutputTokens;
    private final String apiKey;
    private final ObjectMapper mapper;
    private final HttpClient http;
    private final String baseUrl;

    public GeminiAgentModel(@Value("${payday.agent.gemini.model:gemini-3.5-flash-lite}") String model,
                            @Value("${payday.agent.max-tokens:4000}") int maxOutputTokens,
                            @Value("${GEMINI_API_KEY:}") String apiKey,
                            @Value("${payday.agent.gemini.base-url:" + BASE + "}") String baseUrl,
                            ObjectMapper mapper) {
        this.model = model;
        this.maxOutputTokens = maxOutputTokens;
        this.apiKey = apiKey;
        this.baseUrl = baseUrl;
        this.mapper = mapper;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    }

    @Override
    public boolean available() {
        return apiKey != null && !apiKey.isBlank();
    }

    @Override
    public String modelName() {
        return model;
    }

    @Override
    public Conversation start(String systemPrompt, List<ToolSpec> tools, String question) {
        ObjectNode request = mapper.createObjectNode();
        request.putObject("systemInstruction").putArray("parts").addObject().put("text", systemPrompt);
        ArrayNode contents = request.putArray("contents");
        ObjectNode first = contents.addObject();
        first.put("role", "user");
        first.putArray("parts").addObject().put("text", question);

        ArrayNode declarations = request.putArray("tools").addObject().putArray("functionDeclarations");
        for (ToolSpec spec : tools) {
            ObjectNode fn = declarations.addObject();
            fn.put("name", spec.name());
            fn.put("description", spec.description());
            ObjectNode params = fn.putObject("parameters");
            params.put("type", "object");
            params.set("properties", mapper.valueToTree(spec.properties()));
            params.set("required", mapper.valueToTree(spec.required()));
        }
        request.putObject("generationConfig").put("maxOutputTokens", maxOutputTokens);
        return new GeminiConversation(request, contents);
    }

    private final class GeminiConversation implements Conversation {

        private final ObjectNode request;
        private final ArrayNode contents;
        // names of the calls in the last reply, gemini wants them on each functionResponse
        private final List<ToolCall> pending = new ArrayList<>();

        GeminiConversation(ObjectNode request, ArrayNode contents) {
            this.request = request;
            this.contents = contents;
        }

        @Override
        public Reply next() {
            JsonNode response = send(request);
            JsonNode candidate = response.path("candidates").path(0);
            JsonNode content = candidate.path("content");
            if (!content.isMissingNode()) {
                // echo the whole content back untouched so thought signatures survive
                contents.add(content.deepCopy());
            }

            StringBuilder text = new StringBuilder();
            pending.clear();
            int n = 0;
            for (JsonNode part : content.path("parts")) {
                if (part.has("functionCall")) {
                    JsonNode call = part.get("functionCall");
                    String id = call.hasNonNull("id") ? call.get("id").asText() : "call-" + n;
                    Map<String, Object> args = call.has("args")
                            ? mapper.convertValue(call.get("args"), new TypeReference<Map<String, Object>>() { })
                            : Map.of();
                    pending.add(new ToolCall(id, call.path("name").asText(), args));
                    n++;
                } else if (part.has("text") && !part.path("thought").asBoolean(false)) {
                    text.append(part.get("text").asText());
                }
            }
            JsonNode usage = response.path("usageMetadata");
            long in = usage.path("promptTokenCount").asLong(0);
            // thinking tokens are billed as output
            long out = usage.path("candidatesTokenCount").asLong(0) + usage.path("thoughtsTokenCount").asLong(0);
            String finish = candidate.path("finishReason").asText("STOP");
            return new Reply(text.toString(), List.copyOf(pending), pending.isEmpty(), finish, in, out);
        }

        @Override
        public void addToolResults(List<ToolResult> results) {
            ObjectNode turn = contents.addObject();
            turn.put("role", "user");
            ArrayNode parts = turn.putArray("parts");
            // same order the calls came in
            for (ToolResult r : results) {
                ToolCall call = pending.stream().filter(c -> c.id().equals(r.toolCallId())).findFirst()
                        .orElseThrow(() -> new IllegalStateException("no pending call " + r.toolCallId()));
                ObjectNode fr = parts.addObject().putObject("functionResponse");
                fr.put("name", call.name());
                if (!call.id().startsWith("call-")) {
                    fr.put("id", call.id());
                }
                ObjectNode body = fr.putObject("response");
                body.set(r.error() ? "error" : "result", parse(r.content()));
            }
        }
    }

    private JsonNode parse(String content) {
        try {
            return mapper.readTree(content);
        } catch (IOException e) {
            return mapper.getNodeFactory().textNode(content);
        }
    }

    /** posts the request, backing off on 429/503 since the free tier has tight rate limits */
    JsonNode send(ObjectNode body) {
        HttpRequest req;
        try {
            req = HttpRequest.newBuilder(URI.create(baseUrl + model + ":generateContent"))
                    .timeout(Duration.ofSeconds(90))
                    .header("Content-Type", "application/json")
                    .header("x-goog-api-key", apiKey)
                    .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body)))
                    .build();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        long waitMs = 5_000;
        for (int attempt = 1; ; attempt++) {
            try {
                HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
                if (res.statusCode() == 200) {
                    return mapper.readTree(res.body());
                }
                boolean retryable = res.statusCode() == 429 || res.statusCode() >= 500;
                if (!retryable || attempt == MAX_TRIES) {
                    // body has google's error message, never the key
                    throw new GeminiException(res.statusCode(), res.body());
                }
                log.warn("gemini returned {}, retry {} in {} ms", res.statusCode(), attempt, waitMs);
            } catch (IOException e) {
                if (attempt == MAX_TRIES) {
                    throw new GeminiException(0, e.toString());
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new GeminiException(0, "interrupted");
            }
            sleep(waitMs);
            waitMs = Math.min(waitMs * 2, 60_000);
        }
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    public static class GeminiException extends RuntimeException {
        public GeminiException(int status, String body) {
            super("gemini request failed (" + status + "): "
                    + (body.length() > 500 ? body.substring(0, 500) + "..." : body));
        }
    }
}
