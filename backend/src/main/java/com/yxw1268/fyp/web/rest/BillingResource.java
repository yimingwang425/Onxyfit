package com.yxw1268.fyp.web.rest;

import com.fasterxml.jackson.databind.JsonNode;
import com.yxw1268.fyp.security.SecurityUtils;
import com.yxw1268.fyp.service.billing.BillingService;
import com.yxw1268.fyp.service.billing.ProRequiredException;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** The account's subscription, and the payment provider's webhook. */
@RestController
@RequestMapping("/api/billing")
public class BillingResource {

    private static final Logger LOG = LoggerFactory.getLogger(BillingResource.class);

    private final BillingService billingService;

    public BillingResource(BillingService billingService) {
        this.billingService = billingService;
    }

    /** {@code GET /billing} : whether this account has Pro, its trial and its subscription. Starts the trial the first time. */
    @GetMapping
    public BillingService.Status status() {
        return billingService.status(SecurityUtils.getCurrentUserLogin().orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED)));
    }

    /**
     * {@code POST /billing/revenuecat} : RevenueCat's webhook. Not signed in: authenticated by the
     * Authorization header configured in RevenueCat's dashboard. Answers 200 to everything it has
     * read, applied or not, so RevenueCat does not retry what will never apply.
     */
    @PostMapping("/revenuecat")
    public ResponseEntity<Map<String, String>> revenueCat(
        @RequestHeader(name = "Authorization", required = false) String authorization,
        @RequestBody(required = false) JsonNode body
    ) {
        if (!billingService.webhookConfigured()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        }
        if (!billingService.webhookAuthorized(authorization)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        String result = billingService.applyRevenueCatEvent(body);
        LOG.info("RevenueCat webhook: {}", result);
        return ResponseEntity.ok(Map.of("result", result));
    }

    /** A Pro feature asked for without Pro: 402, naming the feature, so the app can show the paywall for it. */
    @RestControllerAdvice
    @Order(Ordered.HIGHEST_PRECEDENCE)
    public static class ProRequiredAdvice {

        @ExceptionHandler(ProRequiredException.class)
        public ResponseEntity<Map<String, String>> proRequired(ProRequiredException e) {
            return ResponseEntity.status(HttpStatus.PAYMENT_REQUIRED).body(Map.of("type", "pro_required", "feature", e.getFeature()));
        }
    }
}
