package com.payday.agent;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.core.JsonValue;
import com.anthropic.models.messages.ContentBlock;
import com.anthropic.models.messages.ContentBlockParam;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.StopReason;
import com.anthropic.models.messages.Tool;
import com.anthropic.models.messages.ToolResultBlockParam;
import com.anthropic.models.messages.ToolUseBlock;
import com.fasterxml.jackson.core.type.TypeReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * real backend using the anthropic java sdk. the key comes from ANTHROPIC_API_KEY
 * (env var locally, k8s secret in the cluster), never from config files.
 */
@Component
@ConditionalOnProperty(name = "payday.agent.provider", havingValue = "claude", matchIfMissing = true)
public class ClaudeAgentModel implements AgentModel {

    private final String model;
    private final long maxTokens;
    private final String apiKey;
    private volatile AnthropicClient client;

    public ClaudeAgentModel(@Value("${payday.agent.model:claude-haiku-5-5}") String model,
                            @Value("${payday.agent.max-tokens:4000}") long maxTokens,
                            @Value("${ANTHROPIC_API_KEY:}") String apiKey) {
        this.model = model;
        this.maxTokens = maxTokens;
        this.apiKey = apiKey;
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
        MessageCreateParams.Builder params = MessageCreateParams.builder()
                .model(model)
                .maxTokens(maxTokens)
                .system(systemPrompt)
                .addUserMessage(question);
        for (ToolSpec spec : tools) {
            Tool.InputSchema.Properties.Builder props = Tool.InputSchema.Properties.builder();
            spec.properties().forEach((name, schema) -> props.putAdditionalProperty(name, JsonValue.from(schema)));
            params.addTool(Tool.builder()
                    .name(spec.name())
                    .description(spec.description())
                    .inputSchema(Tool.InputSchema.builder()
                            .properties(props.build())
                            .required(spec.required())
                            .build())
                    .build());
        }
        return new ClaudeConversation(client(), params);
    }

    private AnthropicClient client() {
        if (client == null) {
            synchronized (this) {
                if (client == null) {
                    client = AnthropicOkHttpClient.builder().apiKey(apiKey).build();
                }
            }
        }
        return client;
    }

    private static final class ClaudeConversation implements Conversation {

        private final AnthropicClient client;
        private final MessageCreateParams.Builder params;

        ClaudeConversation(AnthropicClient client, MessageCreateParams.Builder params) {
            this.client = client;
            this.params = params;
        }

        @Override
        public Reply next() {
            Message message = client.messages().create(params.build());
            // keep the whole assistant message (thinking blocks included) in the history
            params.addMessage(message);

            StringBuilder text = new StringBuilder();
            List<ToolCall> calls = new ArrayList<>();
            for (ContentBlock block : message.content()) {
                block.text().ifPresent(t -> text.append(t.text()));
                block.toolUse().ifPresent(t -> calls.add(toCall(t)));
            }
            StopReason stop = message.stopReason().orElse(StopReason.END_TURN);
            boolean done = !stop.equals(StopReason.TOOL_USE) && !stop.equals(StopReason.PAUSE_TURN);
            return new Reply(text.toString(), calls, done, stop.toString(),
                    message.usage().inputTokens(), message.usage().outputTokens());
        }

        @Override
        public void addToolResults(List<ToolResult> results) {
            // all results for one turn go back in a single user message
            List<ContentBlockParam> blocks = results.stream()
                    .map(r -> ContentBlockParam.ofToolResult(ToolResultBlockParam.builder()
                            .toolUseId(r.toolCallId())
                            .content(r.content())
                            .isError(r.error())
                            .build()))
                    .toList();
            params.addUserMessageOfContentBlockParams(blocks);
        }

        private static ToolCall toCall(ToolUseBlock block) {
            Map<String, Object> input = block._input().convert(new TypeReference<Map<String, Object>>() { });
            return new ToolCall(block.id(), block.name(), input == null ? Map.of() : input);
        }
    }
}
