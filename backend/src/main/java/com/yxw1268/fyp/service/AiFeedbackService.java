package com.yxw1268.fyp.service;

import com.yxw1268.fyp.domain.AiFeedback;
import com.yxw1268.fyp.domain.UserProfile;
import com.yxw1268.fyp.domain.enumeration.AiFeature;
import com.yxw1268.fyp.domain.enumeration.AiSignal;
import com.yxw1268.fyp.repository.AiFeedbackRepository;
import com.yxw1268.fyp.repository.UserProfileRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Collects how users react to what the AI made, and rolls it up for the admin quality view.
 *
 * <p>Two kinds of signal: explicit ratings (thumbs up or down, with a reason for a thumbs down),
 * and implicit ones (an assistant proposal accepted or declined). Implicit signals come from every
 * user, not just the few who rate, so the acceptance rate is the steadier of the two.
 */
@Service
@Transactional
public class AiFeedbackService {

    private static final Logger LOG = LoggerFactory.getLogger(AiFeedbackService.class);

    /** Reasons offered for a thumbs down. Fixed codes, so they can be counted. */
    public static final Set<String> REASONS = Set.of(
        "TOO_COMPLEX", // too much cooking or too many ingredients
        "DONT_LIKE", // not to my taste
        "WRONG_NUTRITION", // calories or protein look wrong
        "RESTRICTION", // ignores an allergy or a food I avoid: a safety issue, looked at first
        "NOT_WHAT_I_ASKED", // the assistant misunderstood
        "OTHER"
    );

    /** More than this many ratings from one user in a day are ignored. */
    static final int DAILY_LIMIT_PER_USER = 200;

    public record Rating(
        AiFeature feature,
        AiSignal signal,
        String reason,
        String comment,
        String subject,
        Long planId,
        String ref,
        String traceId
    ) {}

    private final AiFeedbackRepository repository;
    private final UserProfileRepository userProfileRepository;

    public AiFeedbackService(AiFeedbackRepository repository, UserProfileRepository userProfileRepository) {
        this.repository = repository;
        this.userProfileRepository = userProfileRepository;
    }

    /**
     * Save a rating the user gave in the app. Only thumbs up and down can be sent this way.
     *
     * @return false if it was not saved: no profile, an invalid rating, or the daily limit reached
     */
    public boolean rate(String login, Rating rating) {
        if (rating == null || rating.feature() == null || rating.signal() == null || !rating.signal().isExplicit()) {
            return false;
        }
        if (rating.reason() != null && !REASONS.contains(rating.reason())) {
            return false;
        }
        Optional<UserProfile> profile = userProfileRepository.findOneByUserLogin(login);
        if (profile.isEmpty()) {
            return false;
        }
        Instant dayAgo = Instant.now().minus(Duration.ofDays(1));
        if (repository.countByProfileIdAndCreatedAtAfter(profile.orElseThrow().getId(), dayAgo) >= DAILY_LIMIT_PER_USER) {
            return false;
        }
        // a reason only makes sense for a thumbs down
        String reason = rating.signal() == AiSignal.DOWN ? rating.reason() : null;
        save(profile.orElseThrow(), rating.feature(), rating.signal(), reason, rating.comment(), rating.subject(), rating.planId(), rating.ref(), rating.traceId());
        return true;
    }

    /** Record that the user took back a change the coach made without asking. */
    public void recordUndo(UserProfile profile, AiFeature feature, String subject, String ref, String traceId) {
        save(profile, feature, AiSignal.UNDONE, null, null, subject, null, ref, traceId);
    }

    /** Record what the user did with an assistant proposal. */
    public void recordOutcome(UserProfile profile, AiFeature feature, boolean accepted, String subject, String ref, String traceId) {
        save(profile, feature, accepted ? AiSignal.ACCEPTED : AiSignal.DECLINED, null, null, subject, null, ref, traceId);
    }

    private void save(
        UserProfile profile,
        AiFeature feature,
        AiSignal signal,
        String reason,
        String comment,
        String subject,
        Long planId,
        String ref,
        String traceId
    ) {
        AiFeedback feedback = new AiFeedback();
        feedback.setProfile(profile);
        feedback.setFeature(feature);
        feedback.setSignal(signal);
        feedback.setReason(reason);
        feedback.setComment(trim(comment, 280));
        feedback.setSubject(trim(subject, 120));
        feedback.setPlanId(planId);
        feedback.setRef(trim(ref, 64));
        feedback.setTraceId(traceId != null && traceId.matches("[A-Za-z0-9-]{8,64}") ? traceId : null);
        feedback.setCreatedAt(Instant.now());
        repository.save(feedback);
        // one line per signal, carrying the trace id, so feedback can be joined to the model calls
        LOG.info("ai_feedback feature={} signal={} reason={} trace_id={}", feature, signal, reason, feedback.getTraceId());
    }

    /**
     * For each feature over the last {@code days} days: counts of each signal, the share of
     * ratings that were positive, the share of proposals accepted, and the reasons given for
     * thumbs down.
     */
    @Transactional(readOnly = true)
    public Map<String, Object> summary(int days) {
        Instant since = Instant.now().minus(Duration.ofDays(days));
        Map<AiFeature, Map<AiSignal, Long>> counts = new EnumMap<>(AiFeature.class);
        for (Object[] row : repository.countBySignal(since)) {
            counts.computeIfAbsent((AiFeature) row[0], f -> new EnumMap<>(AiSignal.class)).put((AiSignal) row[1], (Long) row[2]);
        }
        Map<AiFeature, Map<String, Long>> reasons = new EnumMap<>(AiFeature.class);
        for (Object[] row : repository.countDownReasons(since)) {
            reasons.computeIfAbsent((AiFeature) row[0], f -> new TreeMap<>()).put((String) row[1], (Long) row[2]);
        }

        Map<String, Object> features = new LinkedHashMap<>();
        for (AiFeature feature : AiFeature.values()) {
            Map<AiSignal, Long> c = counts.getOrDefault(feature, Map.of());
            long up = c.getOrDefault(AiSignal.UP, 0L);
            long down = c.getOrDefault(AiSignal.DOWN, 0L);
            long accepted = c.getOrDefault(AiSignal.ACCEPTED, 0L);
            long declined = c.getOrDefault(AiSignal.DECLINED, 0L);
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("up", up);
            entry.put("down", down);
            entry.put("positiveRate", ratio(up, up + down));
            entry.put("accepted", accepted);
            entry.put("declined", declined);
            entry.put("acceptanceRate", ratio(accepted, accepted + declined));
            entry.put("undone", c.getOrDefault(AiSignal.UNDONE, 0L));
            entry.put("downReasons", reasons.getOrDefault(feature, Map.of()));
            features.put(feature.name(), entry);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("days", days);
        out.put("since", since.toString());
        out.put("features", features);
        return out;
    }

    private static Double ratio(long part, long whole) {
        return whole == 0 ? null : Math.round(10000.0 * part / whole) / 10000.0;
    }

    private static String trim(String value, int max) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String clean = value.strip().replaceAll("[\\r\\n\\t]+", " ");
        return clean.length() <= max ? clean : clean.substring(0, max);
    }
}
