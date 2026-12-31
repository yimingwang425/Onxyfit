package com.yxw1268.fyp.web.rest;

import com.fasterxml.jackson.databind.JsonNode;
import com.yxw1268.fyp.security.SecurityUtils;
import com.yxw1268.fyp.service.agent.McpService;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/**
 * {@code /api/mcp}: the MCP endpoint (Streamable HTTP, stateless, JSON responses). Signed in with a
 * personal access token by {@link com.yxw1268.fyp.web.filter.AgentTokenFilter}.
 */
@RestController
@RequestMapping("/api/mcp")
public class McpResource {

    private final McpService mcp;

    public McpResource(McpService mcp) {
        this.mcp = mcp;
    }

    @PostMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Object> post(@RequestBody(required = false) JsonNode body) {
        String login = SecurityUtils.getCurrentUserLogin().orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        if (body == null) {
            return ResponseEntity.badRequest().body(McpService.error(null, -32700, "Parse error: send one JSON-RPC message."));
        }
        if (body.isArray()) {
            // batches, from clients of older protocol versions
            List<Map<String, Object>> answers = new ArrayList<>();
            body.forEach(m -> mcp.handle(m, login).ifPresent(answers::add));
            return answers.isEmpty() ? ResponseEntity.accepted().build() : ResponseEntity.ok(answers);
        }
        Optional<Map<String, Object>> answer = mcp.handle(body, login);
        return answer.<ResponseEntity<Object>>map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.accepted().build());
    }

    /** No server-initiated stream and no sessions: only POST. */
    @RequestMapping(method = { RequestMethod.GET, RequestMethod.DELETE })
    public ResponseEntity<Void> other() {
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED).header(HttpHeaders.ALLOW, "POST").build();
    }
}
