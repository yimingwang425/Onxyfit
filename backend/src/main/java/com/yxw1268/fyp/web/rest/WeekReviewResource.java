package com.yxw1268.fyp.web.rest;

import com.yxw1268.fyp.security.SecurityUtils;
import com.yxw1268.fyp.service.ReviewReminderService;
import com.yxw1268.fyp.service.WeekReviewService;
import java.time.Instant;
import java.time.LocalDate;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** The weekly review: how last week went, what to work on this week, and which of the coach's notes explains a pattern. */
@RestController
@RequestMapping("/api/review")
public class WeekReviewResource {

    private final WeekReviewService service;
    private final ReviewReminderService reminders;

    public WeekReviewResource(WeekReviewService service, ReviewReminderService reminders) {
        this.service = service;
        this.reminders = reminders;
    }

    @GetMapping
    public WeekReviewService.View get(@RequestParam(name = "date", required = false) LocalDate date) {
        return service.review(login(), date);
    }

    /** @param kind one of the options offered, or null for none */
    public record FocusVM(LocalDate localDate, String kind) {}

    @PutMapping("/focus")
    public WeekReviewService.View choose(@RequestBody FocusVM body) {
        return service.choose(login(), body.localDate(), body.kind());
    }

    public record DateVM(LocalDate localDate) {}

    @PostMapping("/link")
    public WeekReviewService.View link(@RequestBody DateVM body) {
        return service.link(login(), body.localDate());
    }

    /** The Sunday email saying the review is ready. */
    @GetMapping("/reminder")
    public ReviewReminderService.View reminder() {
        return reminders.get(login());
    }

    /** @param zone the user's time zone, such as Asia/Singapore */
    public record ReminderVM(Integer hour, String zone) {}

    @PutMapping("/reminder")
    public ReviewReminderService.View remind(@RequestBody ReminderVM body) {
        return reminders.turnOn(login(), body.hour(), body.zone(), Instant.now());
    }

    @DeleteMapping("/reminder")
    public ReviewReminderService.View stopReminding() {
        return reminders.turnOff(login());
    }

    /** From the email, without signing in. A POST only: mail scanners open every link. */
    @PostMapping("/reminder/off")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void stopFromEmail(@RequestParam("token") String token) {
        reminders.turnOffByToken(token);
    }

    private static String login() {
        return SecurityUtils.getCurrentUserLogin().orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
    }
}
