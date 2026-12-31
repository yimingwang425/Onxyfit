package com.yxw1268.fyp.service.billing;

import com.fasterxml.jackson.databind.JsonNode;
import com.yxw1268.fyp.domain.Subscription;
import com.yxw1268.fyp.repository.SubscriptionRepository;
import com.yxw1268.fyp.repository.UserRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Who has Pro, and keeping that in step with the stores.
 *
 * <p>Every account starts with a free trial of Pro, without a card; it begins the first time the
 * app asks for the account's billing status. After it, the free plan keeps planning, logging and
 * exercise guidance, and Pro adds what makes the plan adapt to the person: automatic progression,
 * repairing the plan when life gets in the way, the weekly "is it working" verdict, proactive
 * follow-up, and unlimited coach messages (the free plan gets a few a day, so logging by message
 * still works).
 *
 * <p>Payments go through RevenueCat, which speaks to the App Store, Google Play and Stripe and
 * tells us about each change with a webhook. The store is the source of truth: this service only
 * mirrors its latest event. Until {@code app.billing.enforced} is on, everyone has Pro.
 */
@Service
public class BillingService {

    private static final Logger LOG = LoggerFactory.getLogger(BillingService.class);

    /** Pro features, as named in a {@link ProRequiredException} and in the app. */
    public static final String COACH = "coach";
    public static final String PROGRESSION = "progression";
    public static final String REPAIR = "repair";
    public static final String INSIGHT = "insight";
    public static final String FOLLOW_UP = "follow_up";
    public static final String ORDER = "order";

    /** A paid period that ended this long ago without an EXPIRATION event is treated as ended anyway. */
    static final Duration EXPIRY_LEEWAY = Duration.ofDays(1);

    private static final Set<String> ACTIVATING = Set.of(
        "INITIAL_PURCHASE",
        "RENEWAL",
        "PRODUCT_CHANGE",
        "UNCANCELLATION",
        "SUBSCRIPTION_EXTENDED",
        "TEMPORARY_ENTITLEMENT_GRANT",
        "NON_RENEWING_PURCHASE"
    );

    private final SubscriptionRepository subscriptionRepository;
    private final UserRepository userRepository;
    private final boolean enforced;
    private final int trialDays;
    private final int freeCoachMessagesPerDay;
    private final String webhookAuth;
    private final boolean acceptSandbox;

    public BillingService(
        SubscriptionRepository subscriptionRepository,
        UserRepository userRepository,
        @Value("${app.billing.enforced:false}") boolean enforced,
        @Value("${app.billing.trial-days:7}") int trialDays,
        @Value("${app.billing.free-coach-messages-per-day:3}") int freeCoachMessagesPerDay,
        @Value("${app.billing.revenuecat-webhook-auth:}") String webhookAuth,
        @Value("${app.billing.accept-sandbox:false}") boolean acceptSandbox
    ) {
        this.subscriptionRepository = subscriptionRepository;
        this.userRepository = userRepository;
        this.enforced = enforced;
        this.trialDays = trialDays;
        this.freeCoachMessagesPerDay = freeCoachMessagesPerDay;
        this.webhookAuth = webhookAuth == null ? "" : webhookAuth.strip();
        this.acceptSandbox = acceptSandbox;
    }

    /**
     * What the app shows and decides with.
     *
     * @param pro whether Pro features are open to this account now
     * @param status TRIAL, ACTIVE, GRACE or EXPIRED, as it stands now (a trial past its end reads EXPIRED)
     * @param enforced whether the free plan's limits apply at all; when not, the app hides upgrade prompts
     * @param billingId what the app logs in to the payment provider with
     */
    public record Status(
        boolean pro,
        String status,
        Instant trialEndsAt,
        Instant periodEndsAt,
        Boolean willRenew,
        String product,
        String store,
        boolean enforced,
        int freeCoachMessagesPerDay,
        String billingId
    ) {}

    /** The account's status, starting its free trial if this is the first time it is asked for. */
    @Transactional
    public Status status(String login) {
        Subscription s = subscriptionRepository.findOneByUserLogin(login).orElseGet(() -> startTrial(login));
        String now = effectiveStatus(s, Instant.now());
        return new Status(
            !enforced || proStatus(now),
            now,
            s.getTrialEndsAt(),
            s.getPeriodEndsAt(),
            s.getWillRenew(),
            s.getProduct(),
            s.getStore(),
            enforced,
            freeCoachMessagesPerDay,
            s.getBillingId()
        );
    }

    /**
     * Whether Pro features are open to this account. An account the app has not asked about yet is
     * at the start of its trial. Never writes, so it is safe inside read-only work.
     */
    @Transactional(readOnly = true)
    public boolean isPro(String login) {
        if (!enforced) {
            return true;
        }
        return subscriptionRepository.findOneByUserLogin(login).map(s -> proStatus(effectiveStatus(s, Instant.now()))).orElse(true);
    }

    /** Throws a {@link ProRequiredException} unless the account has Pro. */
    public void requirePro(String login, String feature) {
        if (!isPro(login)) {
            throw new ProRequiredException(feature);
        }
    }

    /** How many coach messages a day the free plan includes. */
    public int freeCoachMessagesPerDay() {
        return freeCoachMessagesPerDay;
    }

    private Subscription startTrial(String login) {
        // whole seconds: what is stored reads back the same as what this first answer says
        Instant now = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        Subscription s = new Subscription();
        s.setUser(userRepository.findOneByLogin(login).orElseThrow());
        s.setBillingId(UUID.randomUUID().toString());
        s.setStatus(Subscription.TRIAL);
        s.setTrialEndsAt(now.plus(Duration.ofDays(trialDays)));
        s.setUpdatedAt(now);
        return subscriptionRepository.save(s);
    }

    static String effectiveStatus(Subscription s, Instant now) {
        String status = s.getStatus();
        if (Subscription.TRIAL.equals(status)) {
            return now.isBefore(s.getTrialEndsAt()) ? Subscription.TRIAL : Subscription.EXPIRED;
        }
        if (
            (Subscription.ACTIVE.equals(status) || Subscription.GRACE.equals(status)) &&
            s.getPeriodEndsAt() != null &&
            now.isAfter(s.getPeriodEndsAt().plus(EXPIRY_LEEWAY))
        ) {
            return Subscription.EXPIRED;
        }
        return status;
    }

    private static boolean proStatus(String status) {
        return Subscription.TRIAL.equals(status) || Subscription.ACTIVE.equals(status) || Subscription.GRACE.equals(status);
    }

    // ------------------------------------------------------------------ RevenueCat

    /** Whether a webhook request carries the secret configured in RevenueCat; false when none is configured. */
    public boolean webhookAuthorized(String authorization) {
        if (webhookAuth.isEmpty() || authorization == null) {
            return false;
        }
        return MessageDigest.isEqual(webhookAuth.getBytes(StandardCharsets.UTF_8), authorization.strip().getBytes(StandardCharsets.UTF_8));
    }

    public boolean webhookConfigured() {
        return !webhookAuth.isEmpty();
    }

    /**
     * Apply one RevenueCat webhook event. Events for unknown accounts, sandbox purchases (unless
     * accepted), older events than the last one applied, and event types that do not change access
     * are acknowledged and ignored.
     *
     * @return what was done, for the log and the tests
     */
    @Transactional
    public String applyRevenueCatEvent(JsonNode body) {
        JsonNode event = body == null ? null : body.get("event");
        if (event == null || !event.isObject()) {
            return "ignored: no event";
        }
        String type = event.path("type").asText("");
        if ("SANDBOX".equalsIgnoreCase(event.path("environment").asText("")) && !acceptSandbox) {
            return "ignored: sandbox";
        }
        Optional<Subscription> found = findByAnyId(event);
        if (found.isEmpty()) {
            LOG.warn("RevenueCat {} for an unknown account", type);
            return "ignored: unknown account";
        }
        Subscription s = found.orElseThrow();
        Instant at = millis(event.get("event_timestamp_ms"));
        if (at != null && s.getLastEventAt() != null && at.isBefore(s.getLastEventAt())) {
            return "ignored: older than the last event";
        }
        Instant expires = millis(event.get("expiration_at_ms"));
        if (ACTIVATING.contains(type)) {
            s.setStatus(Subscription.ACTIVE);
            s.setWillRenew(!"NON_RENEWING_PURCHASE".equals(type));
        } else if ("CANCELLATION".equals(type)) {
            // still paid until the period ends; EXPIRATION follows then
            s.setWillRenew(false);
        } else if ("BILLING_ISSUE".equals(type)) {
            s.setStatus(Subscription.GRACE);
        } else if ("EXPIRATION".equals(type)) {
            s.setStatus(Subscription.EXPIRED);
            s.setWillRenew(false);
        } else {
            return "ignored: " + type;
        }
        if (expires != null) {
            s.setPeriodEndsAt(expires);
        }
        String product = event.path("product_id").asText(null);
        if (product != null && !product.isBlank()) {
            s.setProduct(product.length() > 64 ? product.substring(0, 64) : product);
        }
        String store = event.path("store").asText(null);
        if (store != null && !store.isBlank()) {
            s.setStore(store.length() > 24 ? store.substring(0, 24) : store);
        }
        if (at != null) {
            s.setLastEventAt(at);
        }
        s.setUpdatedAt(Instant.now());
        subscriptionRepository.save(s);
        return "applied: " + type + " -> " + s.getStatus();
    }

    /** RevenueCat names the buyer by the id the app logged in with, and by any aliases it merged. */
    private Optional<Subscription> findByAnyId(JsonNode event) {
        List<String> ids = new ArrayList<>();
        ids.add(event.path("app_user_id").asText(""));
        ids.add(event.path("original_app_user_id").asText(""));
        event.path("aliases").forEach(a -> ids.add(a.asText("")));
        return ids.stream().filter(id -> !id.isBlank() && id.length() <= 36).distinct().map(subscriptionRepository::findOneByBillingId).flatMap(Optional::stream).findFirst();
    }

    private static Instant millis(JsonNode node) {
        return node != null && node.canConvertToLong() && node.asLong() > 0 ? Instant.ofEpochMilli(node.asLong()) : null;
    }
}
