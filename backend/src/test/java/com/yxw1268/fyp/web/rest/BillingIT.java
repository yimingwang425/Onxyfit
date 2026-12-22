package com.yxw1268.fyp.web.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yxw1268.fyp.IntegrationTest;
import com.yxw1268.fyp.domain.CoachMessage;
import com.yxw1268.fyp.domain.Subscription;
import com.yxw1268.fyp.domain.User;
import com.yxw1268.fyp.domain.UserProfile;
import com.yxw1268.fyp.domain.enumeration.ActivityLevel;
import com.yxw1268.fyp.domain.enumeration.DietPref;
import com.yxw1268.fyp.domain.enumeration.Goal;
import com.yxw1268.fyp.domain.enumeration.MetabolicProfile;
import com.yxw1268.fyp.repository.CoachMessageRepository;
import com.yxw1268.fyp.repository.PlanRepository;
import com.yxw1268.fyp.repository.ProgressLogRepository;
import com.yxw1268.fyp.repository.SubscriptionRepository;
import com.yxw1268.fyp.repository.UserProfileRepository;
import com.yxw1268.fyp.repository.UserRepository;
import com.yxw1268.fyp.repository.WorkoutSetRepository;
import com.yxw1268.fyp.security.AuthoritiesConstants;
import com.yxw1268.fyp.service.MlServiceClient;
import com.yxw1268.fyp.service.UserService;
import com.yxw1268.fyp.service.billing.BillingService;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.commons.lang3.RandomStringUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * Subscriptions: the free trial, what the free plan keeps and what it holds back, and the
 * RevenueCat webhook. The test configuration enforces the free plan's limits.
 */
@AutoConfigureMockMvc
@IntegrationTest
class BillingIT {

    private static final String WEBHOOK_AUTH = "Bearer test-webhook-secret";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper om;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private UserProfileRepository userProfileRepository;

    @Autowired
    private PlanRepository planRepository;

    @Autowired
    private ProgressLogRepository progressLogRepository;

    @Autowired
    private WorkoutSetRepository setRepository;

    @Autowired
    private CoachMessageRepository messageRepository;

    @Autowired
    private SubscriptionRepository subscriptionRepository;

    @Autowired
    private UserService userService;

    @MockBean
    private MlServiceClient mlServiceClient;

    private final List<String> createdLogins = new ArrayList<>();

    @AfterEach
    void cleanup() {
        for (String login : createdLogins) {
            userProfileRepository
                .findOneByUserLogin(login)
                .ifPresent(profile -> {
                    Long id = profile.getId();
                    setRepository.deleteAll(setRepository.findAll().stream().filter(s -> s.getProfile().getId().equals(id)).toList());
                    messageRepository.deleteAll(messageRepository.findAll().stream().filter(m -> m.getProfile().getId().equals(id)).toList());
                    progressLogRepository.deleteAll(progressLogRepository.findAll().stream().filter(l -> l.getProfile().getId().equals(id)).toList());
                    planRepository.deleteAll(planRepository.findAll().stream().filter(p -> p.getProfile().getId().equals(id)).toList());
                    userProfileRepository.delete(profile);
                });
            userService.deleteUser(login);
        }
        createdLogins.clear();
    }

    // ------------------------------------------------------------------ the trial

    @Test
    void theFirstLookStartsASevenDayTrialWithAnAnonymousBillingId() throws Exception {
        User u = newUser();
        assertThat(subscriptionRepository.findOneByUserLogin(u.getLogin())).isEmpty();

        JsonNode status = read(u, "/api/billing");
        assertThat(status.get("pro").asBoolean()).isTrue();
        assertThat(status.get("status").asText()).isEqualTo("TRIAL");
        assertThat(status.get("enforced").asBoolean()).isTrue();
        assertThat(status.get("freeCoachMessagesPerDay").asInt()).isEqualTo(3);
        Instant ends = Instant.parse(status.get("trialEndsAt").asText());
        assertThat(Duration.between(Instant.now(), ends).toHours()).isBetween(167L, 168L);
        // the id the payment provider sees says nothing about who the user is
        String billingId = status.get("billingId").asText();
        assertThat(UUID.fromString(billingId)).isNotNull();
        assertThat(billingId).doesNotContain(u.getLogin());

        // asking again is the same trial, not a new one
        JsonNode again = read(u, "/api/billing");
        assertThat(again.get("billingId").asText()).isEqualTo(billingId);
        assertThat(again.get("trialEndsAt").asText()).isEqualTo(status.get("trialEndsAt").asText());
    }

    @Test
    void anAccountTheAppHasNotAskedAboutYetIsInItsTrial() throws Exception {
        User u = newUser();
        // nothing stored yet: the paid features work, and nothing is written by using them
        JsonNode trend = read(u, "/api/progress-logs/trend");
        assertThat(trend.get("insightLocked").asBoolean()).isFalse();
        assertThat(subscriptionRepository.findOneByUserLogin(u.getLogin())).isEmpty();
    }

    @Test
    void anEndedTrialClosesTheProFeaturesAndKeepsTheRest() throws Exception {
        User u = newUser();
        endTrial(u);

        JsonNode status = read(u, "/api/billing");
        assertThat(status.get("pro").asBoolean()).isFalse();
        assertThat(status.get("status").asText()).isEqualTo("EXPIRED");

        // plan repair: seeing the proposal is free, applying it is Pro
        mockMvc.perform(get("/api/plan-repair").with(as(u))).andExpect(status().isOk());
        send(u, "/api/plan-repair/apply", Map.of("localDate", LocalDate.now(ZoneOffset.UTC).toString()))
            .andExpect(status().isPaymentRequired())
            .andExpect(jsonPath("$.type").value("pro_required"))
            .andExpect(jsonPath("$.feature").value(BillingService.REPAIR));

        // rebuilding a session around less time is Pro; sparing a sore joint is safety and stays free
        putJson(u, "/api/training/setup", Map.of("days", 3)).andExpect(status().isOk());
        LocalDate training = lastTrainingDay();
        send(u, "/api/training/adjust", Map.of("localDate", training.toString(), "minutes", 25))
            .andExpect(status().isPaymentRequired())
            .andExpect(jsonPath("$.feature").value(BillingService.REPAIR));
        send(u, "/api/training/adjust", Map.of("localDate", training.toString(), "avoid", "knee")).andExpect(status().isOk());
        send(u, "/api/training/adjust", Map.of("localDate", training.toString(), "clear", true)).andExpect(status().isOk());

        // the weight trend stays; the measured maintenance is the Pro insight
        JsonNode trend = read(u, "/api/progress-logs/trend");
        assertThat(trend.get("insightLocked").asBoolean()).isTrue();
        assertThat(trend.get("expenditureKcal").isNull()).isTrue();
        assertThat(trend.has("points")).isTrue();

        // no unprompted follow-ups
        mockMvc.perform(get("/api/coach/nudge").with(as(u))).andExpect(status().isNoContent());

        // logging, today's plan and the exercise guides keep working
        mockMvc.perform(get("/api/training/day").with(as(u))).andExpect(status().isOk());
        mockMvc.perform(get("/api/food-log").with(as(u))).andExpect(status().isOk());
    }

    @Test
    void theFreePlanIncludesAFewCoachMessagesADay() throws Exception {
        User u = newUser();
        endTrial(u);
        UserProfile profile = userProfileRepository.findOneByUserLogin(u.getLogin()).orElseThrow();
        for (int i = 0; i < 3; i++) {
            CoachMessage m = new CoachMessage();
            m.setProfile(profile);
            m.setSender(CoachMessage.USER);
            m.setContent("hi " + i);
            m.setCreatedAt(Instant.now());
            messageRepository.save(m);
        }
        JsonNode answer = json(send(u, "/api/coach/message", Map.of("text", "how am I doing?")));
        assertThat(answer.get("kind").asText()).isEqualTo("pro_required");
        assertThat(answer.get("text").asText()).contains("3");
        verify(mlServiceClient, never()).coachStep(any(), any(), anyString());
        // the stand-in reply is not stored as part of the conversation
        assertThat(messageRepository.findAll().stream().filter(m -> m.getProfile().getId().equals(profile.getId()))).hasSize(3);
    }

    @Test
    void theFreePlanRepeatsLastSessionInsteadOfSteppingUp() throws Exception {
        User u = newUser();
        putJson(u, "/api/training/setup", Map.of("days", 3)).andExpect(status().isOk());
        LocalDate day = lastTrainingDay();
        JsonNode main = weighted(read(u, "/api/training/day?date=" + day));
        String id = main.get("id").asText();
        for (int i = 0; i < main.get("sets").asInt(); i++) {
            logSet(u, day.minusDays(5), id, i, 40.0, main.get("high").asInt()).andExpect(status().isOk());
            logSet(u, day.minusDays(3), id, i, 40.0, main.get("high").asInt()).andExpect(status().isOk());
        }
        JsonNode pro = find(read(u, "/api/training/day?date=" + day), id);
        assertThat(pro.get("reason").asText()).isEqualTo("increase");
        assertThat(pro.get("weightKg").asDouble()).isGreaterThan(40.0);

        endTrial(u);
        JsonNode free = find(read(u, "/api/training/day?date=" + day), id);
        assertThat(free.get("reason").asText()).isEqualTo("pro_hold");
        assertThat(free.get("weightKg").asDouble()).isEqualTo(40.0);

        // buying Pro brings the progression back at once
        webhook(event("INITIAL_PURCHASE", billingId(u), Instant.now(), Instant.now().plus(Duration.ofDays(30)))).andExpect(status().isOk());
        assertThat(find(read(u, "/api/training/day?date=" + day), id).get("reason").asText()).isEqualTo("increase");
    }

    // ------------------------------------------------------------------ the webhook

    @Test
    void theWebhookNeedsTheSharedSecret() throws Exception {
        User u = newUser();
        Map<String, Object> body = event("INITIAL_PURCHASE", billingId(u), Instant.now(), Instant.now().plus(Duration.ofDays(30)));
        mockMvc
            .perform(post("/api/billing/revenuecat").contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsBytes(body)))
            .andExpect(status().isUnauthorized());
        mockMvc
            .perform(
                post("/api/billing/revenuecat")
                    .header("Authorization", "Bearer wrong")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(om.writeValueAsBytes(body))
            )
            .andExpect(status().isUnauthorized());
        assertThat(subscriptionRepository.findOneByUserLogin(u.getLogin()).orElseThrow().getStatus()).isEqualTo(Subscription.TRIAL);
    }

    @Test
    void purchasesRenewalsCancellationsAndExpiriesFollowTheStore() throws Exception {
        User u = newUser();
        String id = billingId(u);
        Instant t0 = Instant.now().minus(Duration.ofMinutes(10));
        Instant periodEnd = Instant.now().plus(Duration.ofDays(365));

        assertThat(result(webhook(event("INITIAL_PURCHASE", id, t0, periodEnd)))).startsWith("applied");
        JsonNode bought = read(u, "/api/billing");
        assertThat(bought.get("status").asText()).isEqualTo("ACTIVE");
        assertThat(bought.get("pro").asBoolean()).isTrue();
        assertThat(bought.get("willRenew").asBoolean()).isTrue();
        assertThat(bought.get("product").asText()).isEqualTo("onyxfit_pro_annual");
        assertThat(bought.get("store").asText()).isEqualTo("APP_STORE");

        // cancelling keeps Pro until the paid period ends
        assertThat(result(webhook(event("CANCELLATION", id, t0.plusSeconds(60), periodEnd)))).startsWith("applied");
        JsonNode cancelled = read(u, "/api/billing");
        assertThat(cancelled.get("pro").asBoolean()).isTrue();
        assertThat(cancelled.get("willRenew").asBoolean()).isFalse();

        // a late, older event does not undo a newer one
        assertThat(result(webhook(event("RENEWAL", id, t0.plusSeconds(30), periodEnd)))).startsWith("ignored");
        assertThat(read(u, "/api/billing").get("willRenew").asBoolean()).isFalse();

        // a failed renewal is a grace period, still Pro
        assertThat(result(webhook(event("BILLING_ISSUE", id, t0.plusSeconds(90), periodEnd)))).startsWith("applied");
        assertThat(read(u, "/api/billing").get("status").asText()).isEqualTo("GRACE");
        assertThat(read(u, "/api/billing").get("pro").asBoolean()).isTrue();

        assertThat(result(webhook(event("EXPIRATION", id, t0.plusSeconds(120), Instant.now())))).startsWith("applied");
        JsonNode expired = read(u, "/api/billing");
        assertThat(expired.get("status").asText()).isEqualTo("EXPIRED");
        assertThat(expired.get("pro").asBoolean()).isFalse();
    }

    @Test
    void sandboxUnknownAndUninterestingEventsAreAcknowledgedAndIgnored() throws Exception {
        User u = newUser();
        String id = billingId(u);
        Instant end = Instant.now().plus(Duration.ofDays(30));

        Map<String, Object> sandbox = event("INITIAL_PURCHASE", id, Instant.now(), end);
        eventOf(sandbox).put("environment", "SANDBOX");
        assertThat(result(webhook(sandbox))).isEqualTo("ignored: sandbox");

        assertThat(result(webhook(event("INITIAL_PURCHASE", UUID.randomUUID().toString(), Instant.now(), end)))).isEqualTo(
            "ignored: unknown account"
        );
        assertThat(result(webhook(event("TEST", id, Instant.now(), end)))).isEqualTo("ignored: TEST");
        assertThat(result(webhook(Map.of("api_version", "1.0")))).isEqualTo("ignored: no event");
        assertThat(subscriptionRepository.findOneByUserLogin(u.getLogin()).orElseThrow().getStatus()).isEqualTo(Subscription.TRIAL);

        // a purchase made before RevenueCat merged the app's id is found through its aliases
        Map<String, Object> aliased = event("INITIAL_PURCHASE", "$RCAnonymousID:abc", Instant.now(), end);
        eventOf(aliased).put("aliases", List.of("$RCAnonymousID:abc", id));
        assertThat(result(webhook(aliased))).startsWith("applied");
        assertThat(read(u, "/api/billing").get("status").asText()).isEqualTo("ACTIVE");
    }

    @Test
    void aPaidPeriodLongPastItsEndReadsExpiredEvenWithoutTheEvent() throws Exception {
        User u = newUser();
        String id = billingId(u);
        webhook(event("INITIAL_PURCHASE", id, Instant.now().minus(Duration.ofDays(40)), Instant.now().minus(Duration.ofDays(3)))).andExpect(
            status().isOk()
        );
        JsonNode status = read(u, "/api/billing");
        assertThat(status.get("status").asText()).isEqualTo("EXPIRED");
        assertThat(status.get("pro").asBoolean()).isFalse();
    }

    @Test
    void withoutASecretConfiguredTheWebhookIsOff() {
        BillingService off = new BillingService(subscriptionRepository, userRepository, true, 7, 3, "", false);
        assertThat(off.webhookConfigured()).isFalse();
        assertThat(off.webhookAuthorized("")).isFalse();
        assertThat(off.webhookAuthorized("Bearer anything")).isFalse();
        // and with the limits not enforced, everyone has Pro
        BillingService open = new BillingService(subscriptionRepository, userRepository, false, 7, 3, "x", false);
        assertThat(open.isPro("nobody")).isTrue();
    }

    @Test
    void deletingTheAccountDeletesTheSubscription() throws Exception {
        User u = newUser();
        billingId(u);
        assertThat(subscriptionRepository.findOneByUserLogin(u.getLogin())).isPresent();
        Long userId = u.getId();
        cleanup();
        assertThat(subscriptionRepository.findAll().stream().filter(s -> s.getUser().getId().equals(userId))).isEmpty();
    }

    // ------------------------------------------------------------------ helpers

    private String billingId(User u) throws Exception {
        return read(u, "/api/billing").get("billingId").asText();
    }

    private void endTrial(User u) throws Exception {
        billingId(u);
        Subscription s = subscriptionRepository.findOneByUserLogin(u.getLogin()).orElseThrow();
        s.setTrialEndsAt(Instant.now().minus(Duration.ofHours(1)));
        subscriptionRepository.saveAndFlush(s);
    }

    private static Map<String, Object> event(String type, String appUserId, Instant at, Instant expires) {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("type", type);
        event.put("app_user_id", appUserId);
        event.put("original_app_user_id", appUserId);
        event.put("aliases", List.of(appUserId));
        event.put("product_id", "onyxfit_pro_annual");
        event.put("store", "APP_STORE");
        event.put("environment", "PRODUCTION");
        event.put("event_timestamp_ms", at.toEpochMilli());
        event.put("expiration_at_ms", expires.toEpochMilli());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("api_version", "1.0");
        body.put("event", event);
        return body;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> eventOf(Map<String, Object> body) {
        return (Map<String, Object>) body.get("event");
    }

    private ResultActions webhook(Map<String, Object> body) throws Exception {
        return mockMvc.perform(
            post("/api/billing/revenuecat").header("Authorization", WEBHOOK_AUTH).contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsBytes(body))
        );
    }

    private String result(ResultActions r) throws Exception {
        return json(r).get("result").asText();
    }

    private static LocalDate lastTrainingDay() {
        // a three-day plan trains Monday, Wednesday and Friday; the latest of them up to today
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        LocalDate best = null;
        for (DayOfWeek d : List.of(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY)) {
            LocalDate c = today.with(TemporalAdjusters.previousOrSame(d));
            if (best == null || c.isAfter(best)) {
                best = c;
            }
        }
        return best;
    }

    private static JsonNode weighted(JsonNode day) {
        for (JsonNode e : day.get("exercises")) {
            if ("weight".equals(e.get("load").asText())) {
                return e;
            }
        }
        throw new AssertionError("no weighted exercise in " + day);
    }

    private static JsonNode find(JsonNode day, String id) {
        for (JsonNode e : day.get("exercises")) {
            if (id.equals(e.get("id").asText())) {
                return e;
            }
        }
        throw new AssertionError(id + " not in " + day);
    }

    private User newUser() throws Exception {
        String email = RandomStringUtils.randomAlphabetic(10).toLowerCase() + "@example.com";
        User u = new User();
        u.setLogin(email);
        u.setEmail(email);
        u.setFirstName("Kai");
        u.setPassword(RandomStringUtils.randomAlphanumeric(60));
        u.setActivated(true);
        u.setLangKey("en");
        u = userRepository.saveAndFlush(u);
        createdLogins.add(email);
        UserProfile profile = new UserProfile()
            .age(30)
            .heightCm(new BigDecimal(178))
            .weightKg(new BigDecimal(80))
            .activityLevel(ActivityLevel.MODERATE)
            .goal(Goal.MAINTAIN)
            .dietPref(DietPref.BALANCED)
            .metabolicProfile(MetabolicProfile.PROFILE_1)
            .createdAt(Instant.now());
        profile.setAiConsentAt(java.time.Instant.now());
        profile.setUser(u);
        userProfileRepository.saveAndFlush(profile);
        when(mlServiceClient.mealPlan(any(), any())).thenReturn(Map.of("weeklyMealPlan", new HashMap<>(), "status", "ok"));
        mockMvc.perform(post("/api/plans/generate").with(as(u))).andExpect(status().isOk());
        return u;
    }

    private ResultActions logSet(User u, LocalDate date, String exerciseId, int index, Double weightKg, int reps) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("localDate", date.toString());
        body.put("exerciseId", exerciseId);
        body.put("setIndex", index);
        body.put("weightKg", weightKg);
        body.put("reps", reps);
        return send(u, "/api/training/sets", body);
    }

    private JsonNode read(User u, String path) throws Exception {
        return om.readTree(mockMvc.perform(get(path).with(as(u))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private JsonNode json(ResultActions result) throws Exception {
        return om.readTree(result.andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private static RequestPostProcessor as(User u) {
        return user(u.getLogin()).authorities(() -> AuthoritiesConstants.USER);
    }

    private ResultActions send(User u, String path, Object body) throws Exception {
        return mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsBytes(body)).with(as(u)));
    }

    private ResultActions putJson(User u, String path, Object body) throws Exception {
        return mockMvc.perform(put(path).contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsBytes(body)).with(as(u)));
    }
}
