package com.payday.agent;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;

public final class AgentDtos {

    private AgentDtos() {
    }

    public record AskRequest(@NotBlank @Size(max = 1000) String question) {
    }

    public record ToolCallView(String name, Map<String, Object> input, boolean ok, String result) {
    }

    public record AskResponse(String answer, List<ToolCallView> toolCalls, String model, int iterations,
                              long inputTokens, long outputTokens, String stopReason) {
    }
}
