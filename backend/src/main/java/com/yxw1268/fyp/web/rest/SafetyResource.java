package com.yxw1268.fyp.web.rest;

import com.yxw1268.fyp.security.SecurityUtils;
import com.yxw1268.fyp.service.AiConsentRequiredException;
import com.yxw1268.fyp.service.SafetyService;
import com.yxw1268.fyp.service.SafetyService.Safety;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.util.Map;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

/** The health notice, and the user's consent to their data being processed by the AI model provider. */
@RestController
@RequestMapping("/api/safety")
public class SafetyResource {

    public record Update(Boolean care, Boolean aiConsent, @Size(max = 20) String healthConsent, @Size(max = 20) String terms) {}

    private final SafetyService safetyService;

    public SafetyResource(SafetyService safetyService) {
        this.safetyService = safetyService;
    }

    /** 204 before there is a profile. */
    @GetMapping("")
    public ResponseEntity<Safety> get() {
        return safetyService.get(login()).map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }

    @PutMapping("")
    public Safety update(@Valid @RequestBody Update update) {
        return safetyService.update(login(), update.care(), update.aiConsent(), update.healthConsent(), update.terms());
    }

    private static String login() {
        return SecurityUtils.getCurrentUserLogin().orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
    }

    /** Something that needs the model, without consent: 403 with a type the app turns into the question. */
    @RestControllerAdvice
    @Order(Ordered.HIGHEST_PRECEDENCE)
    public static class AiConsentAdvice {

        @ExceptionHandler(AiConsentRequiredException.class)
        public ResponseEntity<Map<String, String>> consentRequired(AiConsentRequiredException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("type", "ai_consent_required", "detail", e.getMessage()));
        }
    }
}
