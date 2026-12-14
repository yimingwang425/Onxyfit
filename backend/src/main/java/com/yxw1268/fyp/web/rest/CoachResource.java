package com.yxw1268.fyp.web.rest;

import com.yxw1268.fyp.security.SecurityUtils;
import com.yxw1268.fyp.service.coach.CoachService;
import java.time.LocalDate;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/**
 * The coach: talk about your plan and progress, log check-ins by saying them, and confirm, decline
 * or undo what it changes. Also the notes it keeps about you, and today's prompt for the home screen.
 */
@RestController
@RequestMapping("/api/coach")
public class CoachResource {

    private final CoachService coachService;

    public CoachResource(CoachService coachService) {
        this.coachService = coachService;
    }

    /**
     * @param localDate the user's date, so "today" and "yesterday" are theirs
     */
    public record MessageVM(String text, LocalDate localDate) {}

    /** {@code POST /coach/message} : send a message; the answer is the coach's reply with the changes it made or proposes. */
    @PostMapping("/message")
    public CoachService.MessageView message(@RequestBody MessageVM message) {
        return coachService.send(currentLogin(), message.text(), message.localDate());
    }

    /** {@code GET /coach/messages} : the recent conversation, oldest first. */
    @GetMapping("/messages")
    public List<CoachService.MessageView> messages() {
        return coachService.history(currentLogin());
    }

    /** {@code POST /coach/actions/:id/confirm} : carry out a proposal. */
    @PostMapping("/actions/{id}/confirm")
    public CoachService.ActionResult confirm(@PathVariable("id") Long id) {
        return coachService.confirm(currentLogin(), id);
    }

    /** {@code POST /coach/actions/:id/decline} : turn a proposal down. Nothing changes. */
    @PostMapping("/actions/{id}/decline")
    public CoachService.ActionResult decline(@PathVariable("id") Long id) {
        return coachService.decline(currentLogin(), id);
    }

    /** {@code POST /coach/actions/:id/undo} : take back a check-in or note the coach saved. */
    @PostMapping("/actions/{id}/undo")
    public CoachService.ActionResult undo(@PathVariable("id") Long id) {
        return coachService.undo(currentLogin(), id);
    }

    /** {@code GET /coach/notes} : what the coach remembers about the user. */
    @GetMapping("/notes")
    public List<CoachService.NoteView> notes() {
        return coachService.notes(currentLogin());
    }

    /** {@code DELETE /coach/notes/:id} : forget a note. */
    @DeleteMapping("/notes/{id}")
    public ResponseEntity<Void> deleteNote(@PathVariable("id") Long id) {
        return coachService.deleteNote(currentLogin(), id) ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
    }

    /** {@code GET /coach/nudge} : something worth raising today, if anything (204 when not). */
    @GetMapping("/nudge")
    public ResponseEntity<CoachService.Nudge> nudge(@RequestParam(name = "localDate", required = false) LocalDate localDate) {
        return coachService.nudge(currentLogin(), localDate).map(ResponseEntity::ok).orElse(ResponseEntity.noContent().build());
    }

    private static String currentLogin() {
        return SecurityUtils.getCurrentUserLogin().orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
    }
}
