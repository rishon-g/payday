package com.payday.agent;

import com.payday.agent.AgentDtos.AskRequest;
import com.payday.agent.AgentDtos.AskResponse;
import jakarta.validation.Valid;
import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/agent")
public class AgentController {

    private final AgentService agent;

    public AgentController(AgentService agent) {
        this.agent = agent;
    }

    @PostMapping("/ask")
    public AskResponse ask(@Valid @RequestBody AskRequest req) {
        return agent.ask(req.question());
    }

    @ExceptionHandler(AgentService.AgentUnavailableException.class)
    ProblemDetail unavailable(AgentService.AgentUnavailableException e) {
        ProblemDetail p = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, e.getMessage());
        p.setTitle("Agent unavailable");
        p.setType(URI.create("https://payday.dev/problems/agent-unavailable"));
        return p;
    }
}
