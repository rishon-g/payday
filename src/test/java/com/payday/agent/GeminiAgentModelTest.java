package com.payday.agent;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

// checks the json we build and parse, using canned responses so nothing hits google
class GeminiAgentModelTest {

    private final ObjectMapper mapper = new ObjectMapper();

    /** fake that records each request body and hands back canned responses in order */
    private class Canned extends GeminiAgentModel {
        final Deque<String> responses = new ArrayDeque<>();
        final List<JsonNode> sent = new ArrayList<>();

        Canned(String... bodies) {
            super("gemini-test", 1000, "k", "http://unused/", mapper);
            responses.addAll(List.of(bodies));
        }

        @Override
        JsonNode send(ObjectNode body) {
            sent.add(body.deepCopy());
            try {
                return mapper.readTree(responses.removeFirst());
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }
    }

    private static final String CALL = """
            {"candidates":[{"content":{"role":"model","parts":[
              {"functionCall":{"name":"search_employees","args":{"query":"maya"},"id":"abc"},"thoughtSignature":"sig123"}
            ]},"finishReason":"STOP"}],
             "usageMetadata":{"promptTokenCount":100,"candidatesTokenCount":10,"thoughtsTokenCount":5}}
            """;

    private static final String ANSWER = """
            {"candidates":[{"content":{"role":"model","parts":[
              {"text":"thinking...","thought":true},{"text":"Maya Patel is AC-0001."}
            ]},"finishReason":"STOP"}],
             "usageMetadata":{"promptTokenCount":200,"candidatesTokenCount":20}}
            """;

    private AgentModel.Conversation start(Canned model) {
        AgentModel.ToolSpec spec = new AgentModel.ToolSpec("search_employees", "find people",
                Map.of("query", Map.of("type", "string")), List.of("query"));
        return model.start("be helpful", List.of(spec), "who is maya?");
    }

    @Test
    void buildsRequestWithSystemPromptAndTools() {
        Canned model = new Canned(ANSWER);
        start(model).next();

        JsonNode req = model.sent.get(0);
        assertThat(req.at("/systemInstruction/parts/0/text").asText()).isEqualTo("be helpful");
        assertThat(req.at("/contents/0/role").asText()).isEqualTo("user");
        assertThat(req.at("/contents/0/parts/0/text").asText()).isEqualTo("who is maya?");
        JsonNode fn = req.at("/tools/0/functionDeclarations/0");
        assertThat(fn.get("name").asText()).isEqualTo("search_employees");
        assertThat(fn.at("/parameters/type").asText()).isEqualTo("object");
        assertThat(fn.at("/parameters/required/0").asText()).isEqualTo("query");
    }

    @Test
    void parsesFunctionCallAndCountsThinkingAsOutput() {
        Canned model = new Canned(CALL);
        AgentModel.Reply reply = start(model).next();

        assertThat(reply.done()).isFalse();
        assertThat(reply.toolCalls()).singleElement().satisfies(c -> {
            assertThat(c.id()).isEqualTo("abc");
            assertThat(c.name()).isEqualTo("search_employees");
            assertThat(c.input()).containsEntry("query", "maya");
        });
        assertThat(reply.inputTokens()).isEqualTo(100);
        assertThat(reply.outputTokens()).isEqualTo(15);
    }

    @Test
    void echoesModelTurnUnchangedAndSendsFunctionResponse() {
        Canned model = new Canned(CALL, ANSWER);
        AgentModel.Conversation convo = start(model);
        convo.next();
        convo.addToolResults(List.of(new AgentModel.ToolResult("abc", "[{\"name\":\"Maya Patel\"}]", false)));
        AgentModel.Reply reply = convo.next();

        JsonNode second = model.sent.get(1);
        // the thought signature has to survive or gemini 3 gives a 400
        assertThat(second.at("/contents/1/role").asText()).isEqualTo("model");
        assertThat(second.at("/contents/1/parts/0/thoughtSignature").asText()).isEqualTo("sig123");
        JsonNode fr = second.at("/contents/2/parts/0/functionResponse");
        assertThat(second.at("/contents/2/role").asText()).isEqualTo("user");
        assertThat(fr.get("name").asText()).isEqualTo("search_employees");
        assertThat(fr.get("id").asText()).isEqualTo("abc");
        assertThat(fr.at("/response/result/0/name").asText()).isEqualTo("Maya Patel");

        // thought text is skipped, only the real answer comes back
        assertThat(reply.done()).isTrue();
        assertThat(reply.text()).isEqualTo("Maya Patel is AC-0001.");
    }

    @Test
    void errorResultGoesUnderErrorKey() {
        Canned model = new Canned(CALL, ANSWER);
        AgentModel.Conversation convo = start(model);
        convo.next();
        convo.addToolResults(List.of(new AgentModel.ToolResult("abc", "not found", true)));
        convo.next();

        JsonNode fr = model.sent.get(1).at("/contents/2/parts/0/functionResponse");
        assertThat(fr.at("/response/error").asText()).isEqualTo("not found");
    }

    @Test
    void availableOnlyWithKey() {
        assertThat(new GeminiAgentModel("m", 10, "", "x", mapper).available()).isFalse();
        assertThat(new GeminiAgentModel("m", 10, "k", "x", mapper).available()).isTrue();
    }
}
