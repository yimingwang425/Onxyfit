package com.yxw1268.fyp.service;

import com.yxw1268.fyp.domain.CoachNote;
import com.yxw1268.fyp.domain.FoodLog;
import com.yxw1268.fyp.domain.ProgressLog;
import com.yxw1268.fyp.domain.UserProfile;
import com.yxw1268.fyp.domain.WeeklyReview;
import com.yxw1268.fyp.domain.WorkoutSet;
import com.yxw1268.fyp.repository.CoachNoteRepository;
import com.yxw1268.fyp.repository.FoodLogRepository;
import com.yxw1268.fyp.repository.PlanRepository;
import com.yxw1268.fyp.repository.ProgressLogRepository;
import com.yxw1268.fyp.repository.UserProfileRepository;
import com.yxw1268.fyp.repository.WeeklyReviewRepository;
import com.yxw1268.fyp.repository.WorkoutSetRepository;
import com.yxw1268.fyp.service.plan.DayTarget;
import com.yxw1268.fyp.service.plan.LogEntry;
import com.yxw1268.fyp.service.plan.PlanDetails;
import com.yxw1268.fyp.service.plan.SafeGoal;
import com.yxw1268.fyp.service.plan.WeekReview;
import com.yxw1268.fyp.service.plan.WeekReview.Day;
import com.yxw1268.fyp.service.plan.WeekReview.Finding;
import com.yxw1268.fyp.service.plan.WeekReview.Focus;
import com.yxw1268.fyp.service.plan.WeekReview.FocusResult;
import com.yxw1268.fyp.service.plan.WeekReview.Result;
import com.yxw1268.fyp.service.training.ProgramBuilder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * The weekly review: reads the logs for {@link WeekReview} and keeps what the user chose to work on. The
 * model is asked one thing: whether something the coach remembers explains a pattern the engine found.
 */
@Service
@Transactional
public class WeekReviewService {

    private static final Logger LOG = LoggerFactory.getLogger(WeekReviewService.class);

    /** The model is asked again when the patterns or the coach's notes change, this often at most in a week. */
    static final int MAX_ASKED_A_WEEK = 4;
    static final int MAX_COACH_NOTES = 20;
    /** The findings a note about someone's week can explain. */
    private static final Set<String> PATTERNS = Set.of("missed_weekday", "weekend_over", "weekend_under");
    /** Shown instead of a cause that is part of Pro. */
    public static final String LOCKED = "locked";

    /** One day of the strip at the top. */
    public record DayView(LocalDate date, boolean planned, boolean trained, boolean food, boolean weighed) {}

    /**
     * What the plan changed after the week.
     *
     * @param reasons why, in the language of the plan
     */
    public record PlanChange(int kcalBefore, int kcalNow, int sessionsBefore, int sessionsNow, List<String> reasons) {}

    /**
     * Something the coach remembers that explains a pattern.
     *
     * @param code the finding it belongs to
     * @param note the coach's note as it stands
     */
    public record Link(String code, String note) {}

    /**
     * @param available there is a week to look back on
     * @param weekStart the first day of the week being lived now, which the focus is for
     * @param focus what the user is working on this week and how far they are, null when nothing is chosen
     * @param link null when nothing fits, or the model has not been asked
     * @param linkOpen the model can be asked: there is a pattern and a note, and the user agreed to AI processing
     */
    public record View(
        boolean available,
        LocalDate weekStart,
        Result review,
        List<DayView> days,
        PlanChange plan,
        FocusResult focus,
        Link link,
        boolean linkOpen
    ) {
        static View none(LocalDate weekStart) {
            return new View(false, weekStart, null, List.of(), null, null, null, false);
        }
    }

    private final WeeklyReviewRepository repository;
    private final UserProfileRepository userProfileRepository;
    private final PlanRepository planRepository;
    private final ProgressLogRepository progressLogRepository;
    private final FoodLogRepository foodLogRepository;
    private final WorkoutSetRepository setRepository;
    private final CoachNoteRepository noteRepository;
    private final PlanService planService;
    private final MlServiceClient mlServiceClient;

    public WeekReviewService(
        WeeklyReviewRepository repository,
        UserProfileRepository userProfileRepository,
        PlanRepository planRepository,
        ProgressLogRepository progressLogRepository,
        FoodLogRepository foodLogRepository,
        WorkoutSetRepository setRepository,
        CoachNoteRepository noteRepository,
        PlanService planService,
        MlServiceClient mlServiceClient
    ) {
        this.repository = repository;
        this.userProfileRepository = userProfileRepository;
        this.planRepository = planRepository;
        this.progressLogRepository = progressLogRepository;
        this.foodLogRepository = foodLogRepository;
        this.setRepository = setRepository;
        this.noteRepository = noteRepository;
        this.planService = planService;
        this.mlServiceClient = mlServiceClient;
    }

    @Transactional(readOnly = true)
    public View review(String login, LocalDate clientDate) {
        return review(profile(login), FoodLogService.date(clientDate));
    }

    @Transactional(readOnly = true)
    public View review(UserProfile profile, LocalDate today) {
        LocalDate weekStart = today.minusDays(index(today));
        LocalDate to = weekStart.minusDays(1);
        PlanDetails details = planService.currentDetails(profile).orElse(null);
        if (details == null || details.days() == null) {
            return View.none(weekStart);
        }
        LocalDate started = planRepository
            .findFirstByProfileIdOrderByCreatedAtDesc(profile.getId())
            .map(p -> LocalDate.ofInstant(p.getCreatedAt(), ZoneOffset.UTC))
            .orElse(today);
        Plans plans = new Plans(details, started);
        List<Day> days = days(profile, plans, to.minusDays(WeekReview.PATTERN_DAYS - 1L), today);
        List<Day> week = days.stream().filter(d -> !d.date().isBefore(to.minusDays(6)) && !d.date().isAfter(to)).toList();
        PlanDetails.PastWeek then = plans.on(to);
        if (then == null && week.stream().noneMatch(WeekReviewService::active)) {
            return View.none(weekStart);
        }

        PlanService.BodyTrend trend = planService.bodyTrend(profile, to);
        List<LogEntry> logs = planService.recentLogs(profile, to.atTime(12, 0).toInstant(ZoneOffset.UTC), details);
        SafeGoal safe = SafeGoal.of(profile);
        Result result = WeekReview.of(
            new WeekReview.Input(
                safe.goal(),
                safe.held() != null,
                profile.getWeightKg() == null ? 0 : profile.getWeightKg().doubleValue(),
                trend.trendReady() ? trend.weeklyChangeKg() : null,
                WeekReview.slope(logs, to),
                trend.weighInsNeeded(),
                planService.bodySignals(profile, weekStart),
                details.sessionsPerWeek()
            ),
            days.stream().filter(d -> !d.date().isAfter(to)).toList(),
            to,
            focusOf(profile, weekStart.minusDays(7)).orElse(null)
        );
        if (trend.insightLocked() && result.cause() != null && !WeekReview.FAST.equals(result.verdict())) {
            result = withCause(result, LOCKED); // why it isn't working is Pro; losing too fast is a matter of safety
        }

        Optional<WeeklyReview> stored = repository.findByProfileIdAndWeekStart(profile.getId(), weekStart);
        PlanChange change = then == null || !started.isAfter(to) ? null : change(then, details);
        FocusResult focus = focusOf(profile, weekStart)
            // today isn't over, so "within target" is only said of the days before it
            .map(f ->
                WeekReview.progress(
                    f,
                    days
                        .stream()
                        .filter(d -> !d.date().isBefore(weekStart))
                        .filter(d -> d.date().isBefore(today) || !Set.of(WeekReview.ON_TARGET, WeekReview.WEEKEND).contains(f.kind()))
                        .toList()
                )
            )
            .orElse(null);
        List<Finding> patterns = patterns(result);
        List<CoachNote> notes = patterns.isEmpty() ? List.of() : notes(profile);
        String key = key(patterns, notes);
        boolean asked = stored.map(s -> key.equals(s.getLinkKey())).orElse(false);
        return new View(
            true,
            weekStart,
            result,
            week.stream().map(d -> new DayView(d.date(), d.planned(), d.trained(), d.loggedKcal() != null, d.weightKg() != null)).toList(),
            change,
            focus,
            asked ? link(stored.orElseThrow(), notes) : null,
            !asked &&
            !notes.isEmpty() &&
            AiConsent.of(profile).isPresent() &&
            stored.map(WeeklyReview::getAskedCount).orElse(0) < MAX_ASKED_A_WEEK
        );
    }

    /**
     * Whether to tell someone their review is ready: something was logged last week, and they have not
     * already been there and picked what to work on.
     */
    @Transactional(readOnly = true)
    public boolean worthOpening(String login, LocalDate sunday) {
        View v = review(profile(login), sunday);
        return v.available() && v.focus() == null && v.days().stream().anyMatch(d -> d.trained() || d.food() || d.weighed());
    }

    /** Work on one of the things the review offers this week, or on nothing (null). */
    public View choose(String login, LocalDate clientDate, String kind) {
        UserProfile profile = profile(login);
        LocalDate today = FoodLogService.date(clientDate);
        View view = review(profile, today);
        Focus focus = null;
        if (kind != null) {
            focus = view.available()
                ? view.review().options().stream().filter(o -> o.kind().equals(kind)).findFirst().orElse(null)
                : null;
            if (focus == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "That is not one of this week's options.");
            }
        }
        WeeklyReview row = row(profile, view.weekStart());
        row.setFocusKind(focus == null ? null : focus.kind());
        row.setFocusTarget(focus == null ? null : focus.target());
        repository.saveAndFlush(row);
        return review(profile, today);
    }

    /** Ask the model whether a note of the coach's explains one of the patterns. */
    // No transaction: the model call takes seconds and must not hold a database connection
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public View link(String login, LocalDate clientDate) {
        UserProfile profile = profile(login);
        AiConsent consent = AiConsent.require(profile);
        LocalDate today = FoodLogService.date(clientDate);
        View view = review(profile, today);
        if (!view.linkOpen()) {
            return view;
        }
        List<Finding> patterns = patterns(view.review());
        List<CoachNote> notes = notes(profile);
        WeeklyReview row = row(profile, view.weekStart());
        row.setAskedCount(row.getAskedCount() + 1);
        try {
            Map<String, Object> answer = mlServiceClient.reviewLink(
                consent,
                Map.of("patterns", patterns.stream().map(WeekReviewService::pattern).toList(), "userNotes", notes.stream().map(CoachNote::getContent).toList())
            );
            if (answer.containsKey("link")) {
                row.setLinkKey(key(patterns, notes));
                row.setLinkCode(null);
                row.setLinkNoteId(null);
                if (answer.get("link") instanceof Map<?, ?> link && link.get("note") instanceof Integer n && link.get("pattern") instanceof Integer p) {
                    row.setLinkCode(patterns.get(p).code());
                    row.setLinkNoteId(notes.get(n).getId());
                }
            }
        } catch (RuntimeException e) {
            LOG.warn("No link for the weekly review: {}", e.getMessage());
        }
        repository.saveAndFlush(row);
        return review(profile, today);
    }

    public void deleteAllOf(Long profileId) {
        repository.deleteAllByProfileId(profileId);
    }

    // ------------------------------------------------------------------ what the model is told

    private static List<Finding> patterns(Result r) {
        return r.findings().stream().filter(f -> PATTERNS.contains(f.code())).toList();
    }

    /** What is found and on which day; no numbers, no logs. */
    private static Map<String, Object> pattern(Finding f) {
        Object day = f.params().get("day");
        return day == null ? Map.of("code", f.code()) : Map.of("code", f.code(), "day", day);
    }

    private List<CoachNote> notes(UserProfile profile) {
        List<CoachNote> notes = noteRepository.findCurrent(profile.getId(), Instant.now());
        return notes.subList(Math.max(0, notes.size() - MAX_COACH_NOTES), notes.size());
    }

    /** The note is looked up, not copied: one the user deletes is gone from here too. */
    private static Link link(WeeklyReview row, List<CoachNote> notes) {
        return notes
            .stream()
            .filter(n -> n.getId().equals(row.getLinkNoteId()))
            .findFirst()
            .map(n -> new Link(row.getLinkCode(), n.getContent()))
            .orElse(null);
    }

    /** Stands for what the model was asked: other patterns or notes make its answer out of date. */
    private static String key(List<Finding> patterns, List<CoachNote> notes) {
        String asked = patterns.stream().map(WeekReviewService::pattern).map(p -> p.get("code") + ":" + p.get("day")).toList() +
        notes.stream().map(n -> n.getId() + ":" + n.getContent()).toList().toString();
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(asked.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    // ------------------------------------------------------------------ reading the logs

    /** What was planned on a day, whichever plan was in force then. */
    private record Plans(PlanDetails current, LocalDate started) {
        PlanDetails.PastWeek on(LocalDate date) {
            if (!date.isBefore(started) || current.targetHistory() == null) {
                return date.isBefore(started) ? null : of(current.days());
            }
            PlanDetails.PastWeek found = null;
            for (PlanDetails.PastWeek w : current.targetHistory()) {
                if (!w.fromDate().isAfter(date) && w.calories() != null && w.calories().size() == 7) {
                    found = w;
                }
            }
            if (found == null || (found.sessions() != null && found.proteins() != null)) {
                return found;
            }
            // weeks kept before sessions and protein were: read as today's plan has them
            PlanDetails.PastWeek now = of(current.days());
            return new PlanDetails.PastWeek(found.from(), found.calories(), now.proteins(), now.sessions());
        }

        private PlanDetails.PastWeek of(List<DayTarget> days) {
            return new PlanDetails.PastWeek(
                started.toString(),
                days.stream().map(DayTarget::calories).toList(),
                days.stream().map(DayTarget::proteinG).toList(),
                days.stream().map(DayTarget::session).toList()
            );
        }
    }

    private List<Day> days(UserProfile profile, Plans plans, LocalDate from, LocalDate to) {
        Map<LocalDate, List<ProgressLog>> checkIns = progressLogRepository
            .findAllByProfileIdAndLogDateGreaterThanEqualOrderByLogDateAsc(profile.getId(), from)
            .stream()
            .collect(Collectors.groupingBy(ProgressLog::getLogDate));
        Map<LocalDate, List<FoodLog>> food = foodLogRepository
            .findByProfileIdAndLogDateBetweenOrderByLogDateAsc(profile.getId(), from, to)
            .stream()
            .collect(Collectors.groupingBy(FoodLog::getLogDate));
        Set<LocalDate> lifted = setRepository
            .findByProfileIdAndLogDateBetweenOrderByLogDateAscIdAsc(profile.getId(), from, to)
            .stream()
            .map(WorkoutSet::getLogDate)
            .collect(Collectors.toSet());

        List<Day> days = new ArrayList<>();
        for (LocalDate date = from; !date.isAfter(to); date = date.plusDays(1)) {
            List<ProgressLog> logs = checkIns.getOrDefault(date, List.of());
            boolean trained = lifted.contains(date) || logs.stream().anyMatch(l -> Boolean.TRUE.equals(l.getCompletedWorkout()));
            boolean skipped = logs.stream().anyMatch(l -> Boolean.TRUE.equals(l.getWorkoutSkipped()));
            PlanDetails.PastWeek plan = plans.on(date);
            boolean planned = plan != null && ProgramBuilder.isSession(plan.sessions().get(index(date)));
            Integer target = null;
            Integer protein = null;
            if (plan != null) {
                // the same rule the day itself followed (TrainingService.dayKind and targetFor)
                int i = like(plan, index(date), trained || (planned && !skipped));
                target = plan.calories().get(i);
                protein = plan.proteins().get(i);
            }
            List<FoodLog> eaten = food.getOrDefault(date, List.of());
            double kcal = eaten.stream().mapToDouble(f -> f.getKcal() == null ? 0 : f.getKcal()).sum();
            boolean enough =
                eaten.size() >= 2 && kcal >= (target == null ? PlanService.MIN_LOGGED_KCAL : PlanService.LOGGED_SHARE_OF_TARGET * target);
            days.add(
                new Day(
                    date,
                    planned,
                    trained,
                    target,
                    protein,
                    enough ? kcal : null,
                    enough ? eaten.stream().mapToDouble(f -> f.getProteinG() == null ? 0 : f.getProteinG()).sum() : null,
                    logs.stream().filter(l -> l.getWeightKg() != null).map(l -> l.getWeightKg().doubleValue()).findFirst().orElse(null),
                    logs.stream().anyMatch(l -> l.getWaistCm() != null)
                )
            );
        }
        return days;
    }

    /** The weekday whose targets a day takes: its own, or one of the other kind's when it trained on a rest day or the reverse. */
    private static int like(PlanDetails.PastWeek plan, int index, boolean training) {
        if (ProgramBuilder.isSession(plan.sessions().get(index)) == training) {
            return index;
        }
        for (int i = 0; i < 7; i++) {
            if (ProgramBuilder.isSession(plan.sessions().get(i)) == training) {
                return i;
            }
        }
        return index;
    }

    private static boolean active(Day d) {
        return d.trained() || d.loggedKcal() != null || d.weightKg() != null;
    }

    private static PlanChange change(PlanDetails.PastWeek then, PlanDetails now) {
        return new PlanChange(
            average(then.calories()),
            average(now.days().stream().map(DayTarget::calories).toList()),
            (int) then.sessions().stream().filter(ProgramBuilder::isSession).count(),
            now.sessionsPerWeek(),
            now.changes() == null ? List.of() : now.changes()
        );
    }

    private static int average(List<Integer> kcal) {
        return (int) Math.round(kcal.stream().mapToInt(Integer::intValue).average().orElse(0) / 10) * 10;
    }

    // ------------------------------------------------------------------ helpers

    private Optional<Focus> focusOf(UserProfile profile, LocalDate weekStart) {
        return repository
            .findByProfileIdAndWeekStart(profile.getId(), weekStart)
            .filter(r -> r.getFocusKind() != null && r.getFocusTarget() != null)
            .map(r -> new Focus(r.getFocusKind(), r.getFocusTarget()));
    }

    private WeeklyReview row(UserProfile profile, LocalDate weekStart) {
        WeeklyReview row = repository
            .findByProfileIdAndWeekStart(profile.getId(), weekStart)
            .orElseGet(() -> {
                WeeklyReview created = new WeeklyReview();
                created.setProfile(profile);
                created.setWeekStart(weekStart);
                return created;
            });
        row.setUpdatedAt(Instant.now());
        return row;
    }

    private static Result withCause(Result r, String cause) {
        return new Result(
            r.from(),
            r.to(),
            r.verdict(),
            cause,
            r.weeklyChangeKg(),
            r.weighInsNeeded(),
            r.week(),
            r.before(),
            r.findings(),
            r.options(),
            r.last()
        );
    }

    private static int index(LocalDate date) {
        return date.getDayOfWeek().getValue() % 7;
    }

    private UserProfile profile(String login) {
        return userProfileRepository
            .findOneByUserLogin(login)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "Finish setting up your profile first."));
    }
}
