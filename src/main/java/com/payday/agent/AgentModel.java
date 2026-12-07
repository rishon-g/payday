package com.payday.agent;

import java.util.List;
import java.util.Map;

/**
 * the bit of the llm the agent loop needs. the real one talks to claude, tests
 * plug in a scripted fake so they never hit the api (or cost anything).
 */
public interface AgentModel {

    /** schema for one tool the model may call */
    record ToolSpec(String name, String description, Map<String, Object> properties, List<String> required) {
    }

    record ToolCall(String id, String name, Map<String, Object> input) {
    }

    record ToolResult(String toolCallId, String content, boolean error) {
    }

    /** one model turn: some text and maybe tool calls. done means no more calls coming */
    record Reply(String text, List<ToolCall> toolCalls, boolean done, String stopReason,
                 long inputTokens, long outputTokens) {
    }

    interface Conversation {
        Reply next();

        void addToolResults(List<ToolResult> results);
    }

    Conversation start(String systemPrompt, List<ToolSpec> tools, String question);

    String modelName();

    boolean available();
}
