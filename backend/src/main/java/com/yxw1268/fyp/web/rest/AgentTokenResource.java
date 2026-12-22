package com.yxw1268.fyp.web.rest;

import com.yxw1268.fyp.security.SecurityUtils;
import com.yxw1268.fyp.service.agent.AgentTokenService;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** {@code /api/agent-tokens}: the user's personal access tokens for AI assistants (MCP). */
@RestController
@RequestMapping("/api/agent-tokens")
public class AgentTokenResource {

    private final AgentTokenService tokens;

    public AgentTokenResource(AgentTokenService tokens) {
        this.tokens = tokens;
    }

    public record CreateVM(String name) {}

    @GetMapping
    public List<AgentTokenService.TokenView> list() {
        return tokens.list(login());
    }

    /** The token's value is in this response and nowhere else, ever. */
    @PostMapping
    public ResponseEntity<AgentTokenService.Created> create(@RequestBody(required = false) CreateVM body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(tokens.create(login(), body == null ? null : body.name()));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> revoke(@PathVariable Long id) {
        return tokens.revoke(login(), id) ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
    }

    private static String login() {
        return SecurityUtils.getCurrentUserLogin().orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
    }
}
