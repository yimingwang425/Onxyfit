package com.yxw1268.fyp.web.rest;

import com.yxw1268.fyp.security.SecurityUtils;
import com.yxw1268.fyp.service.coach.CoachService;
import com.yxw1268.fyp.service.AiFeedbackService;
import com.yxw1268.fyp.service.MlServiceClient;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Ratings of AI output from the app, and the admin view of AI quality in production.
 */
@RestController
public class AiFeedbackResource {

    private static final Logger LOG = LoggerFactory.getLogger(AiFeedbackResource.class);

    private final AiFeedbackService aiFeedbackService;
    private final MlServiceClient mlServiceClient;
    private final CoachService coachService;

    public AiFeedbackResource(AiFeedbackService aiFeedbackService, MlServiceClient mlServiceClient, CoachService coachService) {
        this.aiFeedbackService = aiFeedbackService;
        this.mlServiceClient = mlServiceClient;
        this.coachService = coachService;
    }

    /**
     * {@code POST /api/ai-feedback} : a thumbs up or down on something the AI made.
     * Answers 204 when saved, 400 when the rating is not valid or can't be saved.
     */
    @PostMapping("/api/ai-feedback")
    public ResponseEntity<Void> rate(@RequestBody AiFeedbackService.Rating rating) {
        String login = SecurityUtils.getCurrentUserLogin().orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        return aiFeedbackService.rate(login, rating) ? ResponseEntity.noContent().build() : ResponseEntity.badRequest().build();
    }

    /**
     * {@code GET /api/admin/ai-quality} : how the AI is doing in production. User feedback per
     * feature over the last {@code days} days, what happened to the coach's changes (confirmed,
     * declined, undone) over the same days, and the meal service's own metrics (success and
     * rejection rates, latency, tokens, cost) since it last started.
     */
    @GetMapping("/api/admin/ai-quality")
    public Map<String, Object> quality(@RequestParam(name = "days", defaultValue = "30") int days) {
        Map<String, Object> out = new LinkedHashMap<>();
        int window = Math.max(1, Math.min(days, 365));
        out.put("feedback", aiFeedbackService.summary(window));
        out.put("coachActions", coachService.actionStats(window));
        try {
            out.put("mealService", mlServiceClient.metrics());
        } catch (Exception e) {
            LOG.warn("Could not read meal service metrics: {}", e.getMessage());
            out.put("mealService", Map.of("error", "unavailable"));
        }
        return out;
    }
}
