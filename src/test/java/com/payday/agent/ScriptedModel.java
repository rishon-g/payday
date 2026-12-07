package com.payday.agent;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/** fake model for tests: plays back canned replies and remembers what it was sent */
class ScriptedModel implements AgentModel {

    final Deque<Reply> script = new ArrayDeque<>();
    final List<ToolResult> received = new ArrayList<>();
    String lastSystemPrompt;
    boolean available = true;

    void reset() {
        script.clear();
        received.clear();
        available = true;
    }

    void callsTool(String name, java.util.Map<String, Object> input) {
        script.add(new Reply("", List.of(new ToolCall("call-" + script.size(), name, input)), false, "tool_use", 100, 20));
    }

    void answers(String text) {
        script.add(new Reply(text, List.of(), true, "end_turn", 100, 20));
    }

    @Override
    public Conversation start(String systemPrompt, List<ToolSpec> tools, String question) {
        lastSystemPrompt = systemPrompt;
        return new Conversation() {
            @Override
            public Reply next() {
                return script.isEmpty() ? new Reply("(no more script)", List.of(), true, "end_turn", 0, 0) : script.poll();
            }

            @Override
            public void addToolResults(List<ToolResult> results) {
                received.addAll(results);
            }
        };
    }

    @Override
    public String modelName() {
        return "scripted";
    }

    @Override
    public boolean available() {
        return available;
    }
}
