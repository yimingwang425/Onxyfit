package com.yxw1268.fyp.service.squad;

import com.yxw1268.fyp.domain.Squad;
import com.yxw1268.fyp.domain.SquadMessage;
import com.yxw1268.fyp.domain.UserProfile;
import com.yxw1268.fyp.repository.SquadMessageRepository;
import com.yxw1268.fyp.repository.SquadRepository;
import com.yxw1268.fyp.repository.UserProfileRepository;
import com.yxw1268.fyp.service.AiConsent;
import com.yxw1268.fyp.service.TrainingService;
import com.yxw1268.fyp.service.TrainingService.DayView;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * When the squad may write to the user first. The rules are here, in code, because they are a promise: the
 * agents only decide what to say, and whether to use the chance at all (most rest days they do not).
 *
 * <ul>
 *   <li>Between nine and nine, on the user's clock.
 *   <li>One chance a day and three messages a week; one a week when the last two got no reaction, none after
 *       three in a row.
 *   <li>Before training, an hour ahead of the time the user gave, never without one, and never once they
 *       have started.
 *   <li>After a missed day only the coach, once, the next morning; nothing for the second in a row.
 *   <li>A user who has not opened the app for a week gets one last message. Then silence until they are back.
 *   <li>Not on a day they asked for quiet, not after the safety card, not from anyone muted.
 * </ul>
 */
@Service
public class SquadReach {

    static final int FIRST_HOUR = 9;
    static final int LAST_HOUR = 21;
    static final int PER_WEEK = 3;
    /** Away for longer than this, nobody writes about today's training any more. */
    static final Duration STILL_AROUND = Duration.ofDays(3);
    static final Duration GONE = Duration.ofDays(7);

    private static final Logger LOG = LoggerFactory.getLogger(SquadReach.class);

    private final SquadRepository squads;
    private final SquadMessageRepository messages;
    private final UserProfileRepository profiles;
    private final TrainingService training;
    private final SquadTalk talk;

    public SquadReach(SquadRepository squads, SquadMessageRepository messages, UserProfileRepository profiles, TrainingService training, SquadTalk talk) {
        this.squads = squads;
        this.messages = messages;
        this.profiles = profiles;
        this.training = training;
        this.talk = talk;
    }

    /**
     * What the rules need to know about a user's training.
     *
     * @param trainsToday a session is planned today and still to be done
     * @param started some of today's session is logged
     * @param missedYesterday yesterday's session was neither done nor called off
     * @param missedBefore so was the one before it
     */
    record Days(boolean trainsToday, boolean started, boolean restToday, boolean missedYesterday, boolean missedBefore) {}

    /** @param lastWeek messages written first in the last seven days; ignored: those since the user last wrote, bumped fists or trained */
    record Written(long lastWeek, long ignored) {}

    /** The rules go by the hour, so twice an hour is enough. On the same minutes as {@code ReviewReminderService}, so the database can sleep between. */
    @Scheduled(cron = "0 */30 * * * *")
    public void reachOut() {
        reachOut(Instant.now());
    }

    void reachOut(Instant now) {
        int asked = 0;
        for (Squad s : squads.findReachable(now)) {
            try {
                String login = s.getUser().getLogin();
                ZonedDateTime local = SquadFacts.local(s, now);
                if (!mayWrite(s, local)) continue;
                UserProfile profile = profiles.findOneByUserLogin(login).orElse(null);
                if (profile == null || AiConsent.of(profile).isEmpty() || profile.getAge() == null || profile.getAge() < SquadService.ADULT) continue;
                String kind = kind(s, local, days(profile, local.toLocalDate()), written(s, now));
                if (kind == null || squads.claimDay(s.getId(), local.toLocalDate()) == 0) continue;
                if ("missed".equals(kind)) squads.setMissed(s.getId(), local.toLocalDate().minusDays(1));
                if ("away".equals(kind)) squads.setAway(s.getId());
                talk.start(s.getId(), login, kind, true);
                asked++;
            } catch (RuntimeException e) {
                LOG.warn("Squad {} could not be looked at", s.getId(), e);
            }
        }
        if (asked > 0) LOG.info("Squads given a chance to write first: {}", asked);
    }

    /** The checks that need nothing but the squad itself. */
    static boolean mayWrite(Squad s, ZonedDateTime local) {
        LocalDate today = local.toLocalDate();
        return (
            s.isProactive() &&
            !s.isAway() &&
            local.getHour() >= FIRST_HOUR &&
            local.getHour() < LAST_HOUR &&
            !today.equals(s.getReachDate()) &&
            !today.equals(s.getQuietDate()) &&
            // the first day has its entrance
            SquadFacts.local(s, s.getCreatedAt()).toLocalDate().isBefore(today)
        );
    }

    /** What to write about now, or null for nothing. */
    static String kind(Squad s, ZonedDateTime local, Days days, Written written) {
        Duration gone = Duration.between(s.getSeenAt(), local.toInstant());
        List<String> muted = SquadTalk.list(s.getMuted());
        boolean partnersMuted = muted.containsAll(SquadTalk.list(s.getPartners()));
        int hour = local.getHour();
        if (gone.compareTo(GONE) >= 0) return partnersMuted || hour < 11 ? null : "away";
        if (gone.compareTo(STILL_AROUND) >= 0) return null;
        if (days.started()) return null;
        if (written.ignored() >= PER_WEEK || written.lastWeek() >= (written.ignored() >= 2 ? 1 : PER_WEEK)) return null;
        LocalDate yesterday = local.toLocalDate().minusDays(1);
        if (days.missedYesterday() && !days.missedBefore() && !muted.contains(SquadService.COACH) && hour >= 10 && !yesterday.equals(s.getMissedDate())) {
            return "missed";
        }
        if (partnersMuted) return null;
        if (days.trainsToday()) return s.getTrainHour() != null && hour == s.getTrainHour() - 1 ? "soon" : null;
        // about one rest day in three, at an hour that is not the same every time
        int dice = Math.floorMod(Objects.hash(s.getId(), local.toLocalDate()), 97);
        return days.restToday() && dice % 3 == 0 && hour == 12 + dice % 7 ? "rest" : null;
    }

    private Days days(UserProfile profile, LocalDate today) {
        DayView day = training.day(profile, today);
        boolean started = day.completed() || day.exercises().stream().anyMatch(e -> !e.done().isEmpty());
        TrainingService.DayKind kind = training.dayKind(profile, today);
        LocalDate yesterday = today.minusDays(1);
        return new Days(kind.planned() && kind.training() && !started, started, !kind.planned(), missed(profile, yesterday), missedBefore(profile, yesterday));
    }

    private boolean missed(UserProfile profile, LocalDate date) {
        TrainingService.DayKind kind = training.dayKind(profile, date);
        if (!kind.planned() || !kind.training()) return false;
        DayView day = training.day(profile, date);
        return !day.completed() && day.exercises().stream().allMatch(e -> e.done().isEmpty());
    }

    /** Whether the last planned session before a date was missed as well. */
    private boolean missedBefore(UserProfile profile, LocalDate date) {
        for (int d = 1; d <= 6; d++) {
            LocalDate earlier = date.minusDays(d);
            if (training.dayKind(profile, earlier).planned()) return missed(profile, earlier);
        }
        return false;
    }

    private Written written(Squad s, Instant now) {
        Instant wrote = messages.findFirstBySquadIdAndSenderOrderByIdDesc(s.getId(), SquadTalk.USER).map(SquadMessage::getCreatedAt).orElse(s.getCreatedAt());
        Instant trained = s.getAfterDate() == null ? s.getCreatedAt() : s.getAfterDate().atStartOfDay(SquadFacts.local(s, now).getZone()).toInstant();
        Instant reacted = s.getReactedAt() == null ? s.getCreatedAt() : s.getReactedAt();
        Instant since = Stream.of(wrote, trained, reacted).max(Instant::compareTo).orElseThrow();
        return new Written(
            messages.countBySquadIdAndProactiveTrueAndCreatedAtAfter(s.getId(), now.minus(Duration.ofDays(7))),
            messages.countBySquadIdAndProactiveTrueAndCreatedAtAfter(s.getId(), since)
        );
    }
}
