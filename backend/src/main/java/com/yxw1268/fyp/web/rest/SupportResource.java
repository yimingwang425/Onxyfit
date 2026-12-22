package com.yxw1268.fyp.web.rest;

import com.yxw1268.fyp.security.SecurityUtils;
import com.yxw1268.fyp.service.SupportService;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** The user's side of customer support: only ever their own conversation. */
@RestController
@RequestMapping("/api/support")
public class SupportResource {

    private final SupportService support;

    public SupportResource(SupportService support) {
        this.support = support;
    }

    public record NewMessage(String text, String client) {}

    /** {@code GET /api/support} : the conversation. Marks it as read; the page asks again every few seconds. */
    @GetMapping
    public SupportService.Conversation read() {
        return support.read(login());
    }

    /** {@code GET /api/support/unread} : how many replies are waiting, for the badge. */
    @GetMapping("/unread")
    public Map<String, Integer> unread() {
        return Map.of("unread", support.unread(login()));
    }

    /** {@code POST /api/support} : write to support. */
    @PostMapping
    public SupportService.Conversation write(@RequestBody NewMessage message) {
        return support.write(login(), message.text(), message.client());
    }

    private static String login() {
        return SecurityUtils.getCurrentUserLogin().orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
    }
}
