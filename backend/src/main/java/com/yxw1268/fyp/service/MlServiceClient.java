package com.yxw1268.fyp.service;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

/**
 * Client for the Flask ML service. The service only accepts calls carrying the shared
 * internal token, so it is never called from the browser.
 */
@Service
public class MlServiceClient {

    public static final String TOKEN_HEADER = "X-Internal-Token";
    public static final String TRACE_HEADER = "X-Trace-Id";
    /** Added to every response: the id under which the meal service logged the model calls. */
    public static final String TRACE_KEY = "traceId";

    private static final Logger LOG = LoggerFactory.getLogger(MlServiceClient.class);

    private final RestTemplate mealPlanTemplate = restTemplate(10_000, 120_000);
    private final RestTemplate swapTemplate = restTemplate(10_000, 75_000);
    private final RestTemplate quickTemplate = restTemplate(10_000, 25_000);
    private final RestTemplate coachTemplate = restTemplate(10_000, 45_000);
    // A photo can take a retry of a 40 s model call
    private final RestTemplate foodTemplate = restTemplate(10_000, 90_000);

    // Several agents think in one round, and may be sent back once
    private final RestTemplate squadTemplate = restTemplate(10_000, 90_000);

    private final String baseUrl;
    private final String token;

    public MlServiceClient(@Value("${app.ml-service.url}") String baseUrl, @Value("${app.ml-service.token:}") String token) {
        this.baseUrl = baseUrl;
        this.token = token;
        if (token.isBlank()) {
            LOG.warn("app.ml-service.token (ML_SERVICE_TOKEN) is not set: the ML service will reject requests");
        }
    }

    /** Ask for a week of meals that meet the given targets. */
    public Map<String, Object> mealPlan(AiConsent consent, Map<String, Object> request) {
        return post(mealPlanTemplate, "/api/meal-plan", request);
    }

    /**
     * The next step of a coach turn: tool calls to run, or the reply. Every step of one turn is
     * sent under the same trace id, so the turn's model calls can be found together.
     */
    public Map<String, Object> coachStep(AiConsent consent, Map<String, Object> request, String traceId) {
        return post(coachTemplate, "/api/coach/step", request, traceId);
    }

    /**
     * Read a meal from a photo and/or a description: {"isFood", "items", "totals", "fromTable", "note"}.
     * Throws HttpClientErrorException with 422 when the model gave no usable answer.
     */
    public Map<String, Object> foodEstimate(AiConsent consent, Map<String, Object> request, String traceId) {
        return post(foodTemplate, "/api/food/estimate", request, traceId);
    }

    /** What a wrongly read food in a photo may be instead: {"foods": [names from the nutrition table]}. */
    public Map<String, Object> foodAlternatives(AiConsent consent, Map<String, Object> request, String traceId) {
        return post(foodTemplate, "/api/food/alternatives", request, traceId);
    }

    /**
     * The dishes on a menu with what each holds: {"isMenu", "typical", "dishes", "unread", "lang"}.
     * Throws HttpClientErrorException with 422 when the model gave no usable answer.
     */
    public Map<String, Object> menuRead(AiConsent consent, Map<String, Object> request, String traceId) {
        return post(foodTemplate, "/api/menu/read", request, traceId);
    }

    /** The best orders from dishes read before, for what is left for the meal (no model call). */
    public Map<String, Object> menuChoose(Map<String, Object> request) {
        return post(quickTemplate, "/api/menu/choose", request);
    }

    /** Which of the coach's notes explains a pattern of the weekly review: {"link": {"note", "pattern"} or null}. */
    public Map<String, Object> reviewLink(AiConsent consent, Map<String, Object> request) {
        return post(quickTemplate, "/api/review/link", request);
    }

    /**
     * One round of the training squad: {"beats", "more", "memory"}, or {"danger"} when what the user wrote
     * may mean they are in danger, in which case nobody answers in character.
     */
    public Map<String, Object> squadStep(AiConsent consent, Map<String, Object> request, String traceId) {
        return post(squadTemplate, "/api/squad/step", request, traceId);
    }

    /** The moves that act out a message already sent: {"steps", "memory"}. */
    public Map<String, Object> squadDraw(AiConsent consent, Map<String, Object> request, String traceId) {
        return post(squadTemplate, "/api/squad/draw", request, traceId);
    }

    /** Ask for one meal to replace another. */
    public Map<String, Object> mealSwap(AiConsent consent, Map<String, Object> request) {
        return post(swapTemplate, "/api/meal-swap", request);
    }

    /**
     * Rescale the meals still to eat today so the day lands near its target (no model call):
     * {"status", "meals", "day"}.
     */
    public Map<String, Object> rebalance(Map<String, Object> request) {
        return post(quickTemplate, "/api/plan/rebalance", request);
    }

    /** The meal service's roll-up of model calls and generations since it started. */
    @SuppressWarnings("unchecked")
    public Map<String, Object> metrics() {
        HttpHeaders headers = new HttpHeaders();
        headers.set(TOKEN_HEADER, token);
        ResponseEntity<Map> response = quickTemplate.exchange(
            baseUrl + "/internal/metrics",
            org.springframework.http.HttpMethod.GET,
            new HttpEntity<>(headers),
            Map.class
        );
        return response.getBody() == null ? Map.of() : response.getBody();
    }

    /** Call the service's health check, which needs no token. Throws if it does not answer. */
    public void ping() {
        quickTemplate.getForEntity(baseUrl + "/health", String.class);
    }

    private Map<String, Object> post(RestTemplate template, String path, Map<String, Object> request) {
        // One id per AI operation: the meal service logs its model calls under it, and the app can
        // send it back with the user's feedback, so a thumbs down can be traced to the calls behind it.
        return post(template, path, request, UUID.randomUUID().toString());
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> post(RestTemplate template, String path, Map<String, Object> request, String traceId) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set(TOKEN_HEADER, token);
        headers.set(TRACE_HEADER, traceId);

        long started = System.nanoTime();
        ResponseEntity<Map> response = template.postForEntity(baseUrl + path, new HttpEntity<>(request, headers), Map.class);
        if (!response.getStatusCode().is2xxSuccessful() || response.getBody() == null) {
            throw new IllegalStateException("ML service returned status: " + response.getStatusCode());
        }
        LOG.info("ai_call path={} trace_id={} ms={}", path, traceId, (System.nanoTime() - started) / 1_000_000);
        Map<String, Object> body = new LinkedHashMap<>((Map<String, Object>) response.getBody());
        body.put(TRACE_KEY, traceId);
        return body;
    }

    private static RestTemplate restTemplate(int connectTimeoutMs, int readTimeoutMs) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(connectTimeoutMs);
        factory.setReadTimeout(readTimeoutMs);
        return new RestTemplate(factory);
    }
}
