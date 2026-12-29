package com.yxw1268.fyp.web.rest;

import com.yxw1268.fyp.security.SecurityUtils;
import com.yxw1268.fyp.service.squad.SquadService;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** The training squad: only ever the user's own. */
@RestController
@RequestMapping("/api/squad")
public class SquadResource {

    private final SquadService squad;

    public SquadResource(SquadService squad) {
        this.squad = squad;
    }

    public record NewMessage(String text, Long reply) {}

    /** {@code GET /api/squad} : the squad and its chats, or 204 without one. */
    @GetMapping
    public ResponseEntity<SquadService.View> view() {
        SquadService.View view = squad.view(login());
        return view == null ? ResponseEntity.noContent().build() : ResponseEntity.ok(view);
    }

    /** {@code GET /api/squad/unread} : for the badge, and for today's card. */
    @GetMapping("/unread")
    public SquadService.Badge unread() {
        return squad.badge(login());
    }

    /** {@code POST /api/squad/arrived} : the user is at the gym. The partners may write, or not. */
    @PostMapping("/arrived")
    public SquadService.Badge arrived() {
        return squad.arrived(login());
    }

    @PostMapping
    public SquadService.View create(@RequestBody SquadService.Change change) {
        return squad.create(login(), change);
    }

    /** {@code PUT /api/squad} : what is left out stays as it is. */
    @PutMapping
    public SquadService.View update(@RequestBody SquadService.Change change) {
        return squad.update(login(), change);
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void breakUp() {
        squad.breakUp(login());
    }

    /** {@code GET /api/squad/threads/{thread}} : one chat, "group" or a partner's. Marks it as read. */
    @GetMapping("/threads/{thread}")
    public SquadService.Chat read(@PathVariable("thread") String thread) {
        return squad.read(login(), thread);
    }

    /** {@code POST /api/squad/threads/{thread}} : write, or tap an option of an earlier message. The answers arrive in the chat. */
    @PostMapping("/threads/{thread}")
    public SquadService.Chat write(@PathVariable("thread") String thread, @RequestBody NewMessage message) {
        return squad.write(login(), thread, message.text(), message.reply());
    }

    @PostMapping("/threads/{thread}/retry")
    public SquadService.Chat retry(@PathVariable("thread") String thread) {
        return squad.retry(login(), thread);
    }

    @DeleteMapping("/threads/{thread}")
    public SquadService.Chat clear(@PathVariable("thread") String thread) {
        return squad.clear(login(), thread);
    }

    /** {@code POST /api/squad/after} : training is done. */
    @PostMapping("/after")
    public Map<String, Boolean> after() {
        return Map.of("talking", squad.afterTraining(login()));
    }

    private static String login() {
        return SecurityUtils.getCurrentUserLogin().orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
    }
}
