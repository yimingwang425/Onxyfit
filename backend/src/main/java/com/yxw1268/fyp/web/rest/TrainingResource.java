package com.yxw1268.fyp.web.rest;

import com.yxw1268.fyp.security.SecurityUtils;
import com.yxw1268.fyp.service.TrainingService;
import com.yxw1268.fyp.service.billing.BillingService;
import com.yxw1268.fyp.service.training.ExerciseGuides;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/**
 * Training: today's session with suggested loads, the week, logging sets, swapping exercises,
 * finishing a session, and what the user trains with.
 */
@RestController
@RequestMapping("/api/training")
public class TrainingResource {

    private final TrainingService trainingService;
    private final BillingService billingService;

    public TrainingResource(TrainingService trainingService, BillingService billingService) {
        this.trainingService = trainingService;
        this.billingService = billingService;
    }

    @GetMapping("/day")
    public TrainingService.DayView day(@RequestParam(name = "date", required = false) LocalDate date) {
        return trainingService.day(login(), date);
    }

    @GetMapping("/week")
    public TrainingService.Week week(@RequestParam(name = "date", required = false) LocalDate date) {
        return trainingService.week(login(), date);
    }

    @PostMapping("/sets")
    public TrainingService.SetView logSet(@RequestBody TrainingService.SetRequest body) {
        return trainingService.logSet(login(), body);
    }

    @DeleteMapping("/sets")
    public ResponseEntity<Void> deleteSet(
        @RequestParam(name = "date", required = false) LocalDate date,
        @RequestParam("exerciseId") String exerciseId,
        @RequestParam("setIndex") int setIndex
    ) {
        trainingService.deleteSet(login(), date, exerciseId, setIndex);
        return ResponseEntity.noContent().build();
    }

    public record DateVM(LocalDate localDate) {}

    @PostMapping("/finish")
    public TrainingService.Summary finish(@RequestBody DateVM body) {
        return trainingService.finish(login(), body.localDate());
    }

    @GetMapping("/guides")
    public Map<String, ExerciseGuides.Guide> guides(@RequestParam(name = "ids", required = false) List<String> ids) {
        return trainingService.guides(ids);
    }

    @PutMapping("/settings/{exerciseId}")
    public Map<String, String> saveSettings(@PathVariable("exerciseId") String exerciseId, @RequestBody Map<String, String> body) {
        return trainingService.saveSettings(login(), exerciseId, body);
    }

    @GetMapping("/alternatives")
    public List<Map<String, Object>> alternatives(
        @RequestParam("exerciseId") String exerciseId,
        @RequestParam(name = "avoid", required = false) String avoid
    ) {
        return trainingService.alternatives(login(), exerciseId, avoid);
    }

    public record SkipVM(LocalDate localDate, Boolean skipped) {}

    /** Not training today after all (skipped true), or training again (false): today's food targets follow. */
    @PostMapping("/skip")
    public TrainingService.DayView skip(@RequestBody SkipVM body) {
        return trainingService.skip(login(), body.localDate(), !Boolean.FALSE.equals(body.skipped()));
    }

    public record AdjustVM(LocalDate localDate, Integer minutes, String avoid, java.util.List<String> unavailable, Boolean clear) {}

    /**
     * Today, as it actually is: less time, a joint to spare, equipment that is taken (added to
     * what was already adjusted), or clear to go back to the plan. Rebuilds today's session.
     */
    @PostMapping("/adjust")
    public TrainingService.DayView adjust(@RequestBody AdjustVM body) {
        // sparing a sore joint is safety and stays free; rebuilding the session around less time or
        // taken equipment is plan repair, a Pro feature (swapping one exercise by hand stays free)
        boolean clear = Boolean.TRUE.equals(body.clear());
        if (!clear && (body.minutes() != null || (body.unavailable() != null && !body.unavailable().isEmpty()))) {
            billingService.requirePro(login(), BillingService.REPAIR);
        }
        return trainingService.adjust(login(), body.localDate(), body.minutes(), body.avoid(), body.unavailable(), Boolean.TRUE.equals(body.clear()));
    }

    public record SwapVM(LocalDate localDate, String from, String to) {}

    @PostMapping("/swap")
    public TrainingService.DayView swap(@RequestBody SwapVM body) {
        return trainingService.swap(login(), body.localDate(), body.from(), body.to());
    }

    @GetMapping("/progress")
    public TrainingService.StrengthProgress progress(
        @RequestParam(name = "date", required = false) LocalDate date,
        @RequestParam(name = "days", defaultValue = "84") int days
    ) {
        return trainingService.progress(login(), date, days);
    }

    @GetMapping("/setup")
    public TrainingService.SetupView setup() {
        return trainingService.setup(login());
    }

    @PutMapping("/setup")
    public TrainingService.SetupView updateSetup(@RequestBody TrainingService.SetupRequest body) {
        return trainingService.updateSetup(login(), body);
    }

    private static String login() {
        return SecurityUtils.getCurrentUserLogin().orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
    }
}
