package com.yxw1268.fyp.service.coach;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yxw1268.fyp.domain.CoachAction;
import com.yxw1268.fyp.domain.FoodLog;
import com.yxw1268.fyp.domain.CoachNote;
import com.yxw1268.fyp.domain.ProgressLog;
import com.yxw1268.fyp.domain.UserProfile;
import com.yxw1268.fyp.domain.enumeration.Allergen;
import com.yxw1268.fyp.domain.enumeration.CookingEffort;
import com.yxw1268.fyp.repository.CoachActionRepository;
import com.yxw1268.fyp.repository.CoachNoteRepository;
import com.yxw1268.fyp.repository.ProgressLogRepository;
import com.yxw1268.fyp.repository.UserProfileRepository;
import com.yxw1268.fyp.service.AiConsent;
import com.yxw1268.fyp.service.AiConsentRequiredException;
import com.yxw1268.fyp.service.DietaryRestrictions;
import com.yxw1268.fyp.service.FoodLogService;
import com.yxw1268.fyp.service.MlServiceClient;
import com.yxw1268.fyp.service.PlanRepairService;
import com.yxw1268.fyp.service.PlanService;
import com.yxw1268.fyp.service.TrainingService;
import com.yxw1268.fyp.service.WeekReviewService;
import com.yxw1268.fyp.service.plan.WeekReview;
import com.yxw1268.fyp.service.training.ExerciseLibrary;
import com.yxw1268.fyp.service.training.ProgramBuilder;
import com.yxw1268.fyp.service.training.DayOverride;
import com.yxw1268.fyp.service.ProgressLogService;
import com.yxw1268.fyp.service.dto.PlanDTO;
import com.yxw1268.fyp.service.plan.DayTarget;
import com.yxw1268.fyp.service.plan.PlanDetails;
import com.yxw1268.fyp.service.plan.PlanEngine;
import com.yxw1268.fyp.service.plan.Lang;
import com.yxw1268.fyp.service.plan.PlanTargets;
import com.yxw1268.fyp.service.plan.SafeGoal;
import com.yxw1268.fyp.service.plan.WeekConstraint;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * The coach's tools: what each one reads, changes or proposes. The model only ever names a tool and
 * its arguments; everything is checked again here, whatever the meal service already checked, and
 * the result each tool returns to the model has the shape in ml-service/evals/coach_fixture.json.
 *
 * <p>Risk decides what happens to a write. A check-in, a note, or forgetting a note is applied at
 * once and can be undone for a day. A meal swap, a change to this week's training or to food
 * preferences, and a weight far from the last weigh-in wait for the user to confirm.
 */
@Service
@Transactional
public class CoachTools {

    private static final Logger LOG = LoggerFactory.getLogger(CoachTools.class);

    static final String[] DAY_NAMES = { "Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday" };
    static final Set<String> SLOTS = Set.of("breakfast", "lunch", "dinner", "snack");
    static final List<String> SLOT_ORDER = List.of("breakfast", "lunch", "dinner", "snack");
    static final Set<String> MOODS = Set.of("Energetic", "Neutral", "Tired", "Stressed");
    static final Set<String> NOTE_CATEGORIES = Set.of("INJURY", "SCHEDULE", "PREFERENCE", "GOAL", "OTHER");
    static final Set<String> PAGES = Set.of("home", "meals", "training", "progress", "profile", "notes", "order");
    static final Set<Integer> PERIODS = Set.of(7, 30, 90);

    public static final Set<String> READ_TOOLS = Set.of("get_today", "get_week_plan", "get_progress", "explain_plan", "get_meal", "open_page");
    public static final Set<String> AUTO_WRITES = Set.of("log_checkin", "log_food", "remember", "forget");
    public static final Set<String> CONFIRM_WRITES = Set.of("swap_meal", "set_week_constraint", "update_preferences", "rebalance_today", "adjust_today", "set_equipment");

    /** Confirmed changes that can still be undone afterwards. */
    public static final Set<String> UNDOABLE_CHANGES = Set.of("rebalance_today", "adjust_today", "set_equipment");

    static final double MIN_WAIST_CM = 40;
    static final double MAX_WAIST_CM = 250;

    /** A weight further than this from the last weigh-in, or outside the plausible range, is confirmed first. */
    static final double UNUSUAL_WEIGHT_CHANGE_KG = 3.0;
    static final double MIN_PLAUSIBLE_KG = 30;
    static final double MAX_PLAUSIBLE_KG = 250;
    /** Never stored, confirmed or not (the same limits as the check-in page). */
    static final double MIN_WEIGHT_KG = 20;
    static final double MAX_WEIGHT_KG = 400;
    static final int CHECKIN_DAYS_BACK = 7;

    static final Duration PROPOSAL_TTL = Duration.ofHours(24);
    static final Duration UNDO_WINDOW = Duration.ofDays(1);
    static final Duration INJURY_NOTE_TTL = Duration.ofDays(30);
    static final int MAX_NOTES = 30;
    static final int MAX_NOTE_LENGTH = 160;

    /**
     * What a tool call did.
     *
     * @param result what the model is told
     * @param action the change made or proposed, if any (already saved)
     * @param page the page to offer the user, for open_page
     */
    public record Outcome(Map<String, Object> result, CoachAction action, String page) {
        static Outcome of(Map<String, Object> result) {
            return new Outcome(result, null, null);
        }

        static Outcome error(String message) {
            return new Outcome(Map.of("error", message), null, null);
        }
    }

    /** What confirming a proposal did. */
    public record Applied(boolean ok, String text, PlanDTO plan) {}

    private final PlanService planService;
    private final ProgressLogService progressLogService;
    private final ProgressLogRepository progressLogRepository;
    private final UserProfileRepository userProfileRepository;
    private final CoachNoteRepository noteRepository;
    private final CoachActionRepository actionRepository;
    private final MlServiceClient mlServiceClient;
    private final FoodLogService foodLogService;
    private final TrainingService trainingService;
    private final PlanRepairService planRepairService;
    private final WeekReviewService weekReviewService;
    private final ObjectMapper objectMapper;

    public CoachTools(
        PlanService planService,
        ProgressLogService progressLogService,
        ProgressLogRepository progressLogRepository,
        UserProfileRepository userProfileRepository,
        CoachNoteRepository noteRepository,
        CoachActionRepository actionRepository,
        MlServiceClient mlServiceClient,
        FoodLogService foodLogService,
        PlanRepairService planRepairService,
        WeekReviewService weekReviewService,
        TrainingService trainingService,
        ObjectMapper objectMapper
    ) {
        this.trainingService = trainingService;
        this.foodLogService = foodLogService;
        this.planRepairService = planRepairService;
        this.weekReviewService = weekReviewService;
        this.planService = planService;
        this.progressLogService = progressLogService;
        this.progressLogRepository = progressLogRepository;
        this.userProfileRepository = userProfileRepository;
        this.noteRepository = noteRepository;
        this.actionRepository = actionRepository;
        this.mlServiceClient = mlServiceClient;
        this.objectMapper = objectMapper;
    }

    // ------------------------------------------------------------------ context

    /** What the model is given with every step: today, the profile, the last weight and the notes. */
    @Transactional(readOnly = true)
    public Map<String, Object> context(UserProfile profile, LocalDate today) {
        Map<String, Object> p = new LinkedHashMap<>();
        SafeGoal safe = SafeGoal.of(profile);
        p.put("goal", safe.goal() == null ? null : safe.goal().name());
        if (safe.held() != null) {
            p.put("weightLossOff", safe.held().name());
        }
        p.put("dietPref", profile.getDietPref() == null ? null : profile.getDietPref().name());
        p.put("cookingEffort", (profile.getCookingEffort() == null ? CookingEffort.SIMPLE : profile.getCookingEffort()).name());
        p.put("allergies", DietaryRestrictions.parseAllergies(profile.getAllergies()).stream().map(Enum::name).toList());
        p.put("dislikes", DietaryRestrictions.parseDislikes(profile.getFoodDislikes()));

        Map<String, Object> context = new LinkedHashMap<>();
        context.put("today", today.toString());
        context.put("weekday", DAY_NAMES[dayIndex(today)]);
        context.put("profile", p);
        context.put("latestWeightKg", profile.getWeightKg() == null ? null : round1(profile.getWeightKg().doubleValue()));
        context.put("hasPlan", planService.currentDetails(profile).isPresent());
        context.put(
            "notes",
            noteRepository
                .findCurrent(profile.getId(), Instant.now())
                .stream()
                .map(n -> {
                    Map<String, Object> note = new LinkedHashMap<>();
                    note.put("id", n.getId());
                    note.put("category", n.getCategory());
                    note.put("text", n.getContent());
                    note.put("since", n.getCreatedAt().atZone(java.time.ZoneOffset.UTC).toLocalDate().toString());
                    return note;
                })
                .toList()
        );
        return context;
    }

    // ------------------------------------------------------------------ dispatch

    /**
     * Run one tool call.
     *
     * @param mayPropose false once this turn already holds a proposal: one at a time
     */
    public Outcome execute(String tool, Map<String, Object> args, UserProfile profile, LocalDate today, String traceId, boolean mayPropose) {
        Map<String, Object> a = args == null ? Map.of() : args;
        try {
            return switch (tool == null ? "" : tool) {
                case "get_today" -> getToday(profile, today);
                case "get_week_plan" -> getWeekPlan(profile, today);
                case "get_progress" -> getProgress(profile, today, a);
                case "explain_plan" -> explainPlan(profile);
                case "get_meal" -> getMeal(profile, a);
                case "open_page" -> openPage(a);
                case "log_checkin" -> logCheckin(profile, today, a, traceId, mayPropose);
                case "log_food" -> logFood(profile, today, a, traceId);
                case "remember" -> remember(profile, a, traceId);
                case "forget" -> forget(profile, a, traceId);
                case "swap_meal" -> mayPropose ? proposeMealSwap(profile, a, traceId) : oneProposal();
                case "set_week_constraint" -> mayPropose ? proposeWeekConstraint(profile, a, traceId) : oneProposal();
                case "update_preferences" -> mayPropose ? proposePreferences(profile, a, traceId) : oneProposal();
                case "rebalance_today" -> mayPropose ? proposeRebalance(profile, today, a, traceId) : oneProposal();
                case "adjust_today" -> mayPropose ? proposeAdjustToday(profile, today, a, traceId) : oneProposal();
                case "set_equipment" -> mayPropose ? proposeEquipment(profile, a, traceId) : oneProposal();
                default -> Outcome.error("There is no tool called " + tool + ".");
            };
        } catch (RuntimeException e) {
            LOG.warn("Coach tool {} failed: {}", tool, e.getMessage());
            return Outcome.error("That did not work. Tell the user it could not be done right now.");
        }
    }

    /** For the nudges: whether the user trained on a day. */
    public boolean trainedOn(UserProfile profile, LocalDate date) {
        return trainingService.trainedOn(profile, date);
    }

    private static Outcome oneProposal() {
        return Outcome.error("One proposal per turn: one is already waiting for the user. Mention this one so they can ask next.");
    }

    // ------------------------------------------------------------------ reads

    private Outcome getToday(UserProfile profile, LocalDate today) {
        Optional<PlanDetails> detailsOpt = planService.currentDetails(profile);
        if (detailsOpt.isEmpty()) {
            return noPlan();
        }
        int index = dayIndex(today);
        DayTarget day = dayOf(detailsOpt.orElseThrow(), index);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("date", today.toString());
        result.put("weekday", DAY_NAMES[index]);
        if (day != null) {
            Map<String, Object> session = new LinkedHashMap<>();
            session.put("name", day.session());
            session.put("training", day.training());
            // what the training engine has for today, with the suggested load from the user's own log
            session.put("exercises", day.training() ? trainingService.exercisesForCoach(profile, today, false) : List.of());
            result.put("session", session);
            result.put("targets", targets(day));
        }
        Map<String, Object> meals = new LinkedHashMap<>();
        Map<String, Map<String, Object>> ofDay = planService.currentMealsOfDay(profile, index);
        for (String slot : SLOT_ORDER) {
            Map<String, Object> meal = ofDay.get(slot);
            if (meal != null) {
                Map<String, Object> brief = new LinkedHashMap<>();
                brief.put("name", meal.get("name"));
                brief.put("calories", meal.get("calories"));
                meals.put(slot, brief);
            }
        }
        result.put("meals", meals);
        Optional<ProgressLog> log = progressLogRepository.findFirstByProfileIdAndLogDateOrderByIdAsc(profile.getId(), today);
        Map<String, Object> checkin = new LinkedHashMap<>();
        checkin.put("weightKg", log.map(ProgressLog::getWeightKg).map(w -> round1(w.doubleValue())).orElse(null));
        checkin.put("workoutDone", log.map(ProgressLog::getCompletedWorkout).map(Boolean.TRUE::equals).orElse(false));
        checkin.put("mood", log.map(ProgressLog::getMood).orElse(null));
        result.put("checkin", checkin);
        result.put("eaten", eaten(foodLogService.day(profile, today)));
        return Outcome.of(result);
    }

    private Outcome getWeekPlan(UserProfile profile, LocalDate today) {
        Optional<PlanDetails> detailsOpt = planService.currentDetails(profile);
        if (detailsOpt.isEmpty()) {
            return noPlan();
        }
        PlanDetails details = detailsOpt.orElseThrow();
        LocalDate start = weekStart(today);
        String[] schedule = TrainingService.schedule(details);
        List<Map<String, Object>> days = new ArrayList<>();
        for (DayTarget d : details.days()) {
            Map<String, Object> day = new LinkedHashMap<>();
            day.put("weekday", DAY_NAMES[d.day()]);
            day.put("date", start.plusDays(d.day()).toString());
            day.put("session", d.session());
            day.put("exercises", trainingService.exerciseNames(profile, schedule, d.day(), false));
            day.put("calories", d.calories());
            day.put("proteinG", d.proteinG());
            days.add(day);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("weekStart", start.toString());
        result.put("sessionsPerWeek", details.sessionsPerWeek());
        result.put("recoveryWeek", details.recoveryWeek());
        result.put("weekConstraint", constraintMap(details.weekConstraint()));
        result.put("days", days);
        return Outcome.of(result);
    }

    private Outcome getProgress(UserProfile profile, LocalDate today, Map<String, Object> args) {
        int period = integer(args.get("periodDays")).filter(PERIODS::contains).orElse(30);
        LocalDate from = today.minusDays(period - 1L);
        LocalDate lastWeekStart = weekStart(today).minusDays(7);
        LocalDate earliest = from.isBefore(lastWeekStart) ? from : lastWeekStart;
        List<ProgressLog> logs = progressLogRepository
            .findAllByProfileIdAndLogDateGreaterThanEqualOrderByLogDateAsc(profile.getId(), earliest.minusDays(35))
            .stream()
            .filter(l -> !l.getLogDate().isAfter(today))
            .toList();
        List<ProgressLog> inPeriod = logs.stream().filter(l -> !l.getLogDate().isBefore(from)).toList();
        List<ProgressLog> weighIns = inPeriod.stream().filter(l -> l.getWeightKg() != null).toList();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("periodDays", period);
        result.put("weighIns", weighIns.size());
        Double first = weighIns.isEmpty() ? null : round1(weighIns.get(0).getWeightKg().doubleValue());
        Double latest = weighIns.isEmpty() ? null : round1(weighIns.get(weighIns.size() - 1).getWeightKg().doubleValue());
        result.put("firstWeightKg", first);
        result.put("latestWeightKg", latest);
        result.put("changeKg", first == null || weighIns.size() < 2 ? null : round1(latest - first));
        // the energy model: the weight with water swings filtered out, and what the body really burns
        PlanService.BodyTrend body = planService.bodyTrend(profile, today);
        result.put("trendWeightKg", body.trendKg() == null ? null : round1(body.trendKg()));
        result.put("trendKgPerWeek", body.trendReady() && body.weeklyChangeKg() != null ? round2(body.weeklyChangeKg()) : null);
        // every key is always there (null when unknown), so the shape the evals assume holds
        result.put("weighInsNeededForTrend", body.trendReady() ? 0 : body.weighInsNeeded());
        Map<String, Object> burn = null;
        if (body.expenditureKcal() != null) {
            burn = new LinkedHashMap<>();
            burn.put("measuredMaintenanceKcal", body.expenditureKcal());
            burn.put("uncertaintyKcal", body.expenditureSdKcal());
            burn.put("from", body.expenditureFromFood() ? "weigh-ins and food log" : "weigh-ins against plan targets");
            burn.put("formulaKcal", body.formulaKcal());
        }
        result.put("expenditure", burn);
        result.put(
            "intakeLastTwoWeeks",
            body.loggedAvgKcal() != null && body.targetAvgKcal() != null && body.loggedDays() >= 3
                ? Map.of("loggedDays", body.loggedDays(), "averageKcal", body.loggedAvgKcal(), "targetKcal", body.targetAvgKcal())
                : null
        );
        Map<String, Object> waist = null;
        if (!body.waist().isEmpty()) {
            waist = new LinkedHashMap<>();
            waist.put("latestCm", body.waist().get(body.waist().size() - 1).cm());
            waist.put("latestDate", body.waist().get(body.waist().size() - 1).date().toString());
            waist.put("changeCmOver4Weeks", body.waistChangeCm());
        }
        result.put("waist", waist);

        int planned = planService.currentDetails(profile).map(PlanDetails::sessionsPerWeek).orElse(0);
        LocalDate thisWeekStart = weekStart(today);
        Map<String, Object> workouts = new LinkedHashMap<>();
        workouts.put("thisWeek", Map.of("done", countWorkouts(logs, thisWeekStart, today), "planned", planned));
        workouts.put("lastWeek", Map.of("done", countWorkouts(logs, lastWeekStart, thisWeekStart.minusDays(1)), "planned", planned));
        workouts.put("inPeriod", countWorkouts(logs, from, today));
        result.put("workouts", workouts);

        // the weekly review's own conclusions, so the coach says the same as the page
        result.put("lastWeekReview", weekReview(profile, today));

        Map<String, Integer> moods = new TreeMap<>();
        inPeriod.stream().map(ProgressLog::getMood).filter(MOODS::contains).forEach(m -> moods.merge(m, 1, Integer::sum));
        result.put("moods", moods);
        result.put("checkinStreakDays", streak(logs, today));
        result.put("lastCheckin", logs.isEmpty() ? null : logs.get(logs.size() - 1).getLogDate().toString());
        return Outcome.of(result);
    }

    private Map<String, Object> weekReview(UserProfile profile, LocalDate today) {
        WeekReviewService.View view = weekReviewService.review(profile, today);
        if (!view.available()) {
            return null;
        }
        Map<String, Object> review = new LinkedHashMap<>();
        review.put("verdict", view.review().verdict());
        review.put("cause", view.review().cause());
        review.put("findings", view.review().findings().stream().map(CoachTools::named).toList());
        review.put("lastWeeksFocus", view.review().last());
        review.put("thisWeeksFocus", view.focus());
        return review;
    }

    /** A finding with its weekday by name: the model would have to guess which day 5 is. */
    private static WeekReview.Finding named(WeekReview.Finding f) {
        if (!(f.params().get("day") instanceof Integer day)) {
            return f;
        }
        Map<String, Object> params = new LinkedHashMap<>(f.params());
        params.put("day", DAY_NAMES[day]);
        return new WeekReview.Finding(f.code(), f.good(), params);
    }

    private Outcome explainPlan(UserProfile profile) {
        Optional<PlanDTO> planOpt = planService.currentPlan(profile);
        Optional<PlanDetails> detailsOpt = planService.currentDetails(profile);
        if (planOpt.isEmpty() || detailsOpt.isEmpty()) {
            return noPlan();
        }
        PlanDetails details = detailsOpt.orElseThrow();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("goal", SafeGoal.of(profile).goal() == null ? null : SafeGoal.of(profile).goal().name());
        result.put("averageCalories", planOpt.orElseThrow().getCaloriesKcal());
        result.put("formulaMaintenanceKcal", details.formulaMaintenanceKcal());
        result.put("learnedAdjustmentKcal", details.calorieAdjustmentKcal());
        result.put("maintenanceKcal", details.maintenanceKcal());
        result.put("sessionsPerWeek", details.sessionsPerWeek());
        result.put("recoveryWeek", details.recoveryWeek());
        result.put("weekConstraint", constraintMap(details.weekConstraint()));
        result.put("reasons", details.reasons() == null ? List.of() : details.reasons());
        result.put("weeklyReport", planOpt.orElseThrow().getWeeklyReport());
        return Outcome.of(result);
    }

    private Outcome getMeal(UserProfile profile, Map<String, Object> args) {
        Optional<Integer> day = dayArg(args);
        Optional<String> slot = slotArg(args);
        if (day.isEmpty() || slot.isEmpty()) {
            return Outcome.error("day must be 0 to 6 and slot one of breakfast, lunch, dinner, snack.");
        }
        Optional<Map<String, Object>> meal = planService.currentMeal(profile, day.orElseThrow(), slot.orElseThrow());
        if (meal.isEmpty()) {
            return planService.currentDetails(profile).isEmpty()
                ? noPlan()
                : Outcome.error("There is no " + DAY_NAMES[day.orElseThrow()] + " " + slot.orElseThrow() + " in the plan.");
        }
        Map<String, Object> m = meal.orElseThrow();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("weekday", DAY_NAMES[day.orElseThrow()]);
        result.put("slot", slot.orElseThrow());
        result.put("name", m.get("name"));
        result.put("calories", m.get("calories"));
        result.put("macros", m.get("macros"));
        result.put("ingredients", m.get("ingredients"));
        result.put("recipe", m.get("recipe"));
        return Outcome.of(result);
    }

    private static Outcome openPage(Map<String, Object> args) {
        String target = args.get("target") instanceof String t ? t : "";
        if (!PAGES.contains(target)) {
            return Outcome.error("target must be one of " + String.join(", ", PAGES) + ".");
        }
        return new Outcome(Map.of("ok", true), null, target);
    }

    // ------------------------------------------------------------------ writes applied at once

    private Outcome logCheckin(UserProfile profile, LocalDate today, Map<String, Object> args, String traceId, boolean mayPropose) {
        Optional<LocalDate> dateOpt = dateArg(args.get("date"));
        if (dateOpt.isEmpty()) {
            return Outcome.error("date must be YYYY-MM-DD.");
        }
        LocalDate date = dateOpt.orElseThrow();
        if (date.isAfter(today) || date.isBefore(today.minusDays(CHECKIN_DAYS_BACK))) {
            return Outcome.error("Only today and the last " + CHECKIN_DAYS_BACK + " days can be logged.");
        }
        Double weight = number(args.get("weightKg")).map(CoachTools::round1).orElse(null);
        Double waist = number(args.get("waistCm")).map(CoachTools::round1).orElse(null);
        if (waist != null && (waist < MIN_WAIST_CM || waist > MAX_WAIST_CM)) {
            return Outcome.error("That waist measurement cannot be right. Ask the user to check it.");
        }
        Boolean workout = args.get("workoutDone") instanceof Boolean b ? b : null;
        String mood = args.get("mood") instanceof String m && MOODS.contains(m) ? m : null;
        if (args.get("mood") != null && mood == null) {
            return Outcome.error("mood must be one of Energetic, Neutral, Tired, Stressed.");
        }
        if (weight != null && (weight < MIN_WEIGHT_KG || weight > MAX_WEIGHT_KG)) {
            return Outcome.error("That weight cannot be right. Ask the user to check it.");
        }
        if (weight == null && waist == null && workout == null && mood == null) {
            return Outcome.error("Nothing to log: give a weight, waist, workoutDone or mood.");
        }

        Double previous = previousWeight(profile, date);
        Map<String, Object> checkin = new LinkedHashMap<>();
        checkin.put("date", date.toString());
        checkin.put("weightKg", weight);
        if (waist != null) {
            checkin.put("waistCm", waist);
        }
        checkin.put("workoutDone", workout);
        checkin.put("mood", mood);

        if (weight != null && isUnusualWeight(weight, previous)) {
            if (!mayPropose) {
                return oneProposal();
            }
            Lang l = lang(profile);
            Map<String, Object> preview = preview(
                l.format("Log %s kg?", "记录 %s kg？", fmt(weight)),
                List.of(
                    l.day(dayIndex(date)) + " " + date,
                    previous == null
                        ? l.pick("That is outside the usual range.", "这个数值超出了常见范围。")
                        : l.format("Your last weigh-in was %s kg.", "上次称重是 %s kg。", fmt(previous))
                )
            );
            CoachAction action = save(profile, "log_checkin", CoachAction.PENDING, checkin, preview, null, traceId, PROPOSAL_TTL);
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("awaitingConfirmation", true);
            result.put("date", date.toString());
            result.put("weightKg", weight);
            result.put("previousWeightKg", previous);
            result.put("reason", previous == null ? "outside the usual range" : "far from your last weigh-in");
            return new Outcome(result, action, null);
        }

        String undo = applyCheckin(profile, checkin);
        CoachAction action = save(profile, "log_checkin", CoachAction.APPLIED, checkin, checkinPreview(checkin, lang(profile)), undo, traceId, UNDO_WINDOW);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("applied", true);
        result.putAll(checkin);
        result.put("previousWeightKg", weight == null ? null : previous);
        result.put("changeKg", weight == null || previous == null ? null : round1(weight - previous));
        result.put("checkinStreakDays", streak(progressLogRepository.findAllByProfileIdAndLogDateGreaterThanEqualOrderByLogDateAsc(profile.getId(), today.minusDays(400)), today));
        return new Outcome(result, action, null);
    }

    private Outcome logFood(UserProfile profile, LocalDate today, Map<String, Object> args, String traceId) {
        LocalDate date = dateArg(args.get("date")).orElse(today);
        if (date.isAfter(today) || date.isBefore(today.minusDays(CHECKIN_DAYS_BACK))) {
            return Outcome.error("Only today and the last " + CHECKIN_DAYS_BACK + " days can be logged.");
        }
        String text = args.get("text") instanceof String t ? t.strip() : "";
        if (text.length() < 2) {
            return Outcome.error("text is empty: give what the user ate, in their words.");
        }
        String slot = args.get("slot") instanceof String sl && FoodLogService.SLOTS.contains(sl) ? sl : null;
        Map<String, Object> draft;
        try {
            draft = foodLogService.draft(AiConsent.require(profile), new LinkedHashMap<>(Map.of("text", text.length() > 300 ? text.substring(0, 300) : text)), traceId);
        } catch (ResponseStatusException e) {
            return Outcome.error(
                e.getStatusCode().value() == 422
                    ? "The food could not be worked out from that. Ask the user what it was and roughly how much."
                    : "Food logging is unavailable right now. Tell the user to try again later, or to use Log food on the home screen."
            );
        }
        if (!Boolean.TRUE.equals(draft.get("isFood"))) {
            return Outcome.error("That does not describe food or drink. Ask the user what they ate.");
        }
        FoodLog log;
        try {
            log = foodLogService.saveFromCoach(profile, date, slot, draft);
        } catch (ResponseStatusException e) {
            return Outcome.error(e.getReason() == null ? "The food could not be logged." : e.getReason());
        }
        FoodLogService.Entry entry = foodLogService.view(log);
        FoodLogService.Day day = foodLogService.day(profile, date);

        Lang l = lang(profile);
        List<String> lines = new ArrayList<>();
        lines.add(l.format("%d kcal · %s g protein", "%d kcal · 蛋白质 %s g", entry.kcal(), fmt(entry.proteinG())));
        entry.items().stream().limit(4).forEach(i ->
            lines.add(i.name() + (i.grams() == null ? "" : " " + fmt(i.grams()) + " g") + " · " + i.kcal() + " kcal")
        );
        if (day.target() != null) {
            lines.add(
                l.format(
                    "%s: %d of %d kcal",
                    "%s：已吃 %d / %d kcal",
                    date.equals(today) ? l.pick("Today", "今天") : l.day(dayIndex(date)),
                    day.eaten().kcal(),
                    day.target().kcal()
                )
            );
        }
        Map<String, Object> actionArgs = new LinkedHashMap<>();
        actionArgs.put("date", date.toString());
        actionArgs.put("slot", slot);
        actionArgs.put("text", text);
        CoachAction action = save(
            profile,
            "log_food",
            CoachAction.APPLIED,
            actionArgs,
            preview(l.pick("Logged: ", "已记录：") + entry.title(), lines),
            json(Map.of("foodLogId", log.getId())),
            traceId,
            UNDO_WINDOW
        );

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("applied", true);
        result.put("date", date.toString());
        result.put("slot", slot);
        result.put(
            "items",
            entry
                .items()
                .stream()
                .map(i -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("name", i.name());
                    m.put("grams", i.grams());
                    m.put("kcal", i.kcal());
                    m.put("proteinG", i.proteinG());
                    m.put("estimated", "estimate".equals(i.source()));
                    return m;
                })
                .toList()
        );
        result.put("kcal", entry.kcal());
        result.put("proteinG", entry.proteinG());
        result.put("eaten", eaten(day));
        return new Outcome(result, action, null);
    }

    /** A day's food log as the model sees it: totals, the plan's targets, and each entry in brief. */
    private static Map<String, Object> eaten(FoodLogService.Day day) {
        Map<String, Object> eaten = new LinkedHashMap<>();
        eaten.put("kcal", day.eaten().kcal());
        eaten.put("proteinG", day.eaten().proteinG());
        eaten.put("targetKcal", day.target() == null ? null : day.target().kcal());
        eaten.put("targetProteinG", day.target() == null ? null : day.target().proteinG());
        eaten.put(
            "entries",
            day
                .entries()
                .stream()
                .map(e -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("slot", e.slot());
                    m.put("title", e.title());
                    m.put("kcal", e.kcal());
                    return m;
                })
                .toList()
        );
        return eaten;
    }

    /** Apply a check-in and return what is needed to undo it. */
    private String applyCheckin(UserProfile profile, Map<String, Object> checkin) {
        LocalDate date = LocalDate.parse((String) checkin.get("date"));
        Optional<ProgressLog> before = progressLogRepository.findFirstByProfileIdAndLogDateOrderByIdAsc(profile.getId(), date);
        Map<String, Object> undo = new LinkedHashMap<>();
        undo.put("date", date.toString());
        undo.put("existed", before.isPresent());
        before.ifPresent(log -> {
            undo.put("weightKg", log.getWeightKg());
            undo.put("waistCm", log.getWaistCm());
            undo.put("completedWorkout", log.getCompletedWorkout());
            undo.put("mood", log.getMood());
            undo.put("moodAfterWorkout", log.getMoodAfterWorkout());
        });
        undo.put("profileWeightKg", profile.getWeightKg());

        Double weight = checkin.get("weightKg") instanceof Number n ? n.doubleValue() : null;
        Double waist = checkin.get("waistCm") instanceof Number n ? n.doubleValue() : null;
        progressLogService.checkIn(
            profile,
            date,
            weight == null ? null : BigDecimal.valueOf(weight),
            waist == null ? null : BigDecimal.valueOf(waist),
            (Boolean) checkin.get("workoutDone"),
            (String) checkin.get("mood")
        );
        return json(undo);
    }

    private Outcome remember(UserProfile profile, Map<String, Object> args, String traceId) {
        String category = args.get("category") instanceof String c ? c : "";
        String text = args.get("text") instanceof String t ? t.strip().replaceAll("\\s+", " ") : "";
        if (!NOTE_CATEGORIES.contains(category)) {
            return Outcome.error("category must be one of " + String.join(", ", NOTE_CATEGORIES) + ".");
        }
        if (text.length() < 2) {
            return Outcome.error("text is empty.");
        }
        if (noteRepository.findCurrent(profile.getId(), Instant.now()).size() >= MAX_NOTES) {
            return Outcome.error("The notes are full. Tell the user they can delete old ones on the Notes page.");
        }
        CoachNote note = new CoachNote();
        note.setProfile(profile);
        note.setCategory(category);
        note.setContent(text.length() > MAX_NOTE_LENGTH ? text.substring(0, MAX_NOTE_LENGTH) : text);
        note.setCreatedAt(Instant.now());
        note.setExpiresAt("INJURY".equals(category) ? Instant.now().plus(INJURY_NOTE_TTL) : null);
        note = noteRepository.save(note);

        CoachAction action = save(
            profile,
            "remember",
            CoachAction.APPLIED,
            Map.of("category", category, "text", note.getContent()),
            preview(lang(profile).pick("Noted", "已记下"), List.of(note.getContent())),
            json(Map.of("noteId", note.getId())),
            traceId,
            UNDO_WINDOW
        );
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("applied", true);
        result.put("noteId", note.getId());
        return new Outcome(result, action, null);
    }

    private Outcome forget(UserProfile profile, Map<String, Object> args, String traceId) {
        Optional<Long> id = number(args.get("noteId")).map(Double::longValue);
        Optional<CoachNote> note = id.flatMap(n -> noteRepository.findByIdAndProfileId(n, profile.getId()));
        if (note.isEmpty()) {
            return Outcome.error("noteId must be the id of one of the notes in the context.");
        }
        CoachNote n = note.orElseThrow();
        Map<String, Object> undo = new LinkedHashMap<>();
        undo.put("category", n.getCategory());
        undo.put("text", n.getContent());
        undo.put("createdAt", n.getCreatedAt().toString());
        undo.put("expiresAt", n.getExpiresAt() == null ? null : n.getExpiresAt().toString());
        noteRepository.delete(n);
        CoachAction action = save(
            profile,
            "forget",
            CoachAction.APPLIED,
            Map.of("noteId", n.getId()),
            preview(lang(profile).pick("Forgotten", "已忘掉"), List.of(n.getContent())),
            json(undo),
            traceId,
            UNDO_WINDOW
        );
        return new Outcome(Map.of("applied", true), action, null);
    }

    // ------------------------------------------------------------------ proposals

    private Outcome proposeMealSwap(UserProfile profile, Map<String, Object> args, String traceId) {
        Optional<Integer> dayOpt = dayArg(args);
        Optional<String> slotOpt = slotArg(args);
        if (dayOpt.isEmpty() || slotOpt.isEmpty()) {
            return Outcome.error("day must be 0 to 6 and slot one of breakfast, lunch, dinner, snack.");
        }
        int day = dayOpt.orElseThrow();
        String slot = slotOpt.orElseThrow();
        Optional<Map<String, Object>> currentOpt = planService.currentMeal(profile, day, slot);
        if (currentOpt.isEmpty()) {
            return planService.currentDetails(profile).isEmpty()
                ? noPlan()
                : Outcome.error("There is no " + DAY_NAMES[day] + " " + slot + " in the plan to change.");
        }
        Map<String, Object> current = currentOpt.orElseThrow();
        String wish = args.get("request") instanceof String r ? r.strip() : "";

        Map<String, Object> request = new HashMap<>();
        request.put("slot", slot);
        request.put("calories", positive(current.get("calories"), 500));
        request.put("proteinG", positive(current.get("macros") instanceof Map<?, ?> macros ? macros.get("p") : null, 30));
        if (!wish.isEmpty()) {
            request.put("request", wish.length() > 200 ? wish.substring(0, 200) : wish);
        }
        // not this meal again, nor anything else already eaten that day
        request.put(
            "avoidNames",
            planService.currentMealsOfDay(profile, day).values().stream().map(m -> m.get("name")).filter(String.class::isInstance).distinct().toList()
        );
        request.put("dietPref", profile.getDietPref().name());
        request.put("cookingEffort", (profile.getCookingEffort() == null ? CookingEffort.SIMPLE : profile.getCookingEffort()).name());
        request.put("allergies", DietaryRestrictions.parseAllergies(profile.getAllergies()).stream().map(Enum::name).toList());
        request.put("dislikes", DietaryRestrictions.parseDislikes(profile.getFoodDislikes()));
        // a Chinese user also gets each meal's name and steps in Chinese
        request.put("locale", Lang.of(profile.getLocale()) == Lang.ZH ? "zh" : "en");

        Map<String, Object> response;
        try {
            response = mlServiceClient.mealSwap(AiConsent.require(profile), request);
        } catch (AiConsentRequiredException e) {
            return Outcome.error(e.getMessage());
        } catch (RuntimeException e) {
            LOG.warn("Meal swap call failed: {}", e.getMessage());
            return Outcome.error("No replacement could be made right now. Tell the user to try again in a moment.");
        }
        if (!(response.get("meal") instanceof Map<?, ?> raw) || !(raw.get("name") instanceof String newName)) {
            return Outcome.error(
                "restrictions".equals(response.get("status"))
                    ? "No replacement could be found that respects the user's allergies and foods to avoid. Suggest asking for something different."
                    : "No replacement could be made right now. Tell the user to try again in a moment."
            );
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> meal = new LinkedHashMap<>((Map<String, Object>) raw);

        Lang l = lang(profile);
        Map<String, Object> preview = preview(
            l.format("Replace %s %s", "换掉%s%s", l.day(day), l.slot(slot)),
            List.of(l.pick("Instead of: ", "原来是：") + current.get("name"))
        );
        preview.put("meal", meal);
        // the generation of the new meal is what the user rates, so its trace is the one kept
        String swapTrace = response.get(MlServiceClient.TRACE_KEY) instanceof String t ? t : traceId;
        CoachAction action = save(profile, "swap_meal", CoachAction.PENDING, Map.of("day", day, "slot", slot), preview, null, swapTrace, PROPOSAL_TTL);

        Map<String, Object> brief = new LinkedHashMap<>();
        brief.put("name", newName);
        brief.put("calories", meal.get("calories"));
        brief.put("proteinG", meal.get("macros") instanceof Map<?, ?> macros ? macros.get("p") : null);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("awaitingConfirmation", true);
        result.put("weekday", DAY_NAMES[day]);
        result.put("slot", slot);
        result.put("replaces", current.get("name"));
        result.put("meal", brief);
        return new Outcome(result, action, null);
    }

    private Outcome proposeRebalance(UserProfile profile, LocalDate today, Map<String, Object> args, String traceId) {
        Set<String> skipped = skippedSlots(args);
        PlanRepairService.Proposal proposal = planRepairService.preview(profile, today, skipped);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", proposal.status());
        result.putAll(proposal.day());
        result.put("assumedEatenAsPlanned", proposal.assumedEaten());
        switch (proposal.status()) {
            case "no_plan" -> {
                return noPlan();
            }
            case "unavailable" -> {
                return Outcome.error("Today's meals could not be adjusted right now. Tell the user to try again in a moment.");
            }
            case "on_track" -> {
                result.put("note", "Today is already within 5% of its target with the meals left as planned; nothing needs to change.");
                return Outcome.of(result);
            }
            case "not_possible" -> {
                result.put("note", "No planned meal is left today to adjust. The weekly plan update evens out a day like this; do not suggest eating less tomorrow.");
                return Outcome.of(result);
            }
            default -> {
                // adjusted or partial: a proposal
            }
        }
        Lang l = lang(profile);
        List<String> lines = new ArrayList<>();
        Map<String, Object> meals = new LinkedHashMap<>();
        proposal
            .meals()
            .forEach((slot, meal) -> {
                lines.add(capitalize(l.slot(slot)) + l.pick(": ", "：") + meal.get("before") + " \u2192 " + meal.get("calories") + " kcal");
                meals.put(slot, Map.of("name", String.valueOf(meal.get("name")), "fromKcal", meal.get("before"), "toKcal", meal.get("calories")));
            });
        if ("partial".equals(proposal.status())) {
            lines.add(
                l.format(
                    "Today still ends about %s kcal against %s: that's fine, the weekly update evens it out.",
                    "今天最后大约 %s kcal，目标 %s：没关系，每周更新会把它平衡回来。",
                    proposal.day().get("adjustedKcal"),
                    proposal.day().get("targetKcal")
                )
            );
        }
        Map<String, Object> preview = preview(l.pick("Adjust the rest of today", "调整今天剩下的餐"), lines);
        preview.put("repair", Map.of("status", proposal.status(), "day", proposal.day(), "meals", proposal.meals()));
        CoachAction action = save(
            profile,
            "rebalance_today",
            CoachAction.PENDING,
            Map.of("date", today.toString(), "skipped", List.copyOf(skipped)),
            preview,
            null,
            traceId,
            PROPOSAL_TTL
        );
        result.put("awaitingConfirmation", true);
        result.put("meals", meals);
        result.put(
            "note",
            "partial".equals(proposal.status())
                ? "Portions can only move so far; the rest is evened out by the weekly plan update. Do not suggest skipping meals or eating less tomorrow."
                : null
        );
        return new Outcome(result, action, null);
    }

    private static Set<String> skippedSlots(Map<String, Object> args) {
        Set<String> skipped = new LinkedHashSet<>();
        if (args.get("skipped") instanceof List<?> list) {
            for (Object o : list) {
                if (o instanceof String s && SLOT_ORDER.contains(s)) {
                    skipped.add(s);
                }
            }
        }
        return skipped;
    }

    static Lang lang(UserProfile profile) {
        return Lang.of(profile.getLocale());
    }

    private static String allergenName(Allergen a, Lang l) {
        if (l == Lang.EN) {
            return a.name().toLowerCase().replace('_', ' ');
        }
        return switch (a) {
            case PEANUT -> "花生";
            case TREE_NUT -> "坚果";
            case DAIRY -> "奶制品";
            case EGG -> "鸡蛋";
            case FISH -> "鱼";
            case SHELLFISH -> "贝类/甲壳类";
            case SOY -> "大豆";
            case GLUTEN -> "麸质";
            case SESAME -> "芝麻";
        };
    }

    private static String capitalize(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private Outcome proposeWeekConstraint(UserProfile profile, Map<String, Object> args, String traceId) {
        Optional<PlanDetails> detailsOpt = planService.currentDetails(profile);
        if (detailsOpt.isEmpty()) {
            return noPlan();
        }
        WeekConstraint existing = detailsOpt.orElseThrow().weekConstraint();
        Lang l = lang(profile);
        WeekConstraint constraint;
        String title;
        if (Boolean.TRUE.equals(args.get("clear"))) {
            if (existing == null || existing.isEmpty()) {
                return Outcome.of(Map.of("unchanged", true, "note", "This week is already the user's normal training week."));
            }
            constraint = null;
            title = l.pick("Back to your normal training week", "恢复平常的训练周");
        } else {
            Integer sessions = integer(args.get("maxSessions")).filter(n -> n >= 0 && n <= 7).orElse(null);
            String avoid = args.get("avoid") instanceof String s && (WeekConstraint.UPPER.equals(s) || WeekConstraint.LOWER.equals(s)) ? s : null;
            Integer moveFrom = integer(args.get("moveFrom")).filter(n -> n >= 0 && n <= 6).orElse(null);
            Integer moveTo = integer(args.get("moveTo")).filter(n -> n >= 0 && n <= 6).orElse(null);
            if (sessions == null && avoid == null && (moveFrom == null || moveTo == null)) {
                return Outcome.error("Give maxSessions (0 to 7), avoid (UPPER or LOWER), moveFrom and moveTo, or clear.");
            }
            // a new request adds to what was already asked for this week
            constraint = new WeekConstraint(
                sessions != null ? sessions : existing == null ? null : existing.maxSessions(),
                avoid != null ? avoid : existing == null ? null : existing.avoid(),
                existing == null ? List.of() : existing.moves()
            );
            if (moveFrom != null && moveTo != null) {
                // checked against the week as it is now, with what was already asked
                String[] week = TrainingService.schedule(planService.previewWeekConstraint(profile, constraint).orElseThrow().details());
                WeekConstraint.Move move = new WeekConstraint.Move(moveFrom, moveTo);
                if (!PlanEngine.canMove(week, move)) {
                    return Outcome.error(
                        ProgramBuilder.isSession(week[moveFrom])
                            ? DAY_NAMES[moveTo] + " already has a session: pick a rest day of this week (see get_week_plan)."
                            : DAY_NAMES[moveFrom] + " has no session to move."
                    );
                }
                constraint = constraint.withMove(move);
            }
            title = l.pick("Adjust this week's training", "调整本周训练");
        }

        PlanTargets previewTargets = planService.previewWeekConstraint(profile, constraint).orElseThrow();
        List<DayTarget> days = previewTargets.details().days();
        List<DayTarget> training = days.stream().filter(DayTarget::training).toList();
        List<String> lines = new ArrayList<>();
        String sessionList = training
            .stream()
            .map(d -> (l == Lang.ZH ? l.day(d.day()) : l.day(d.day()).substring(0, 3)) + " " + l.session(d.session()))
            .collect(Collectors.joining(l.pick(", ", "、")));
        lines.add(
            training.isEmpty()
                ? l.pick("No training sessions this week", "本周不安排训练")
                : l.format(
                    "%d training session%s: %s",
                    "%d 次训练：%3$s",
                    training.size(),
                    training.size() == 1 ? "" : "s",
                    sessionList
                )
        );
        Optional<DayTarget> rest = days.stream().filter(d -> !d.training()).findFirst();
        if (!training.isEmpty() && rest.isPresent()) {
            lines.add(
                l.format(
                    "About %d kcal on training days and %d kcal on rest days",
                    "训练日约 %d kcal，休息日约 %d kcal",
                    training.get(0).calories(),
                    rest.orElseThrow().calories()
                )
            );
        } else {
            lines.add(l.format("About %d kcal a day", "每天约 %d kcal", previewTargets.caloriesKcal()));
        }
        lines.add(
            l.pick(
                "Your meals stay as they are. On a day you no longer train, leave out the workout-fuel part of the snack.",
                "餐食不变。不再训练的那天，加餐里训练补能的部分可以不吃。"
            )
        );
        if (constraint != null) {
            lines.add(l.pick("This applies to this week only.", "只对本周生效。"));
        }

        Map<String, Object> stored = new LinkedHashMap<>();
        stored.put("clear", constraint == null);
        stored.put("maxSessions", constraint == null ? null : constraint.maxSessions());
        stored.put("avoid", constraint == null ? null : constraint.avoid());
        stored.put("moves", constraint == null ? List.of() : constraint.moves().stream().map(m -> List.of(m.from(), m.to())).toList());
        CoachAction action = save(profile, "set_week_constraint", CoachAction.PENDING, stored, preview(title, lines), null, traceId, PROPOSAL_TTL);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("awaitingConfirmation", true);
        result.put("sessionsPerWeek", training.size());
        result.put("avoid", constraint == null ? null : constraint.avoid());
        result.put("days", training.stream().map(d -> Map.of("weekday", DAY_NAMES[d.day()], "session", d.session())).toList());
        return new Outcome(result, action, null);
    }

    private static List<WeekConstraint.Move> moves(Object stored) {
        if (!(stored instanceof List<?> list)) {
            return List.of();
        }
        List<WeekConstraint.Move> out = new ArrayList<>();
        for (Object o : list) {
            if (o instanceof List<?> pair && pair.size() == 2 && pair.get(0) instanceof Number a && pair.get(1) instanceof Number b) {
                out.add(new WeekConstraint.Move(a.intValue(), b.intValue()));
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ today's session, as today is

    private static final Map<String, String[]> JOINT_NAMES = Map.of(
        "knee", new String[] { "knees", "膝盖" },
        "lower_back", new String[] { "lower back", "腰" },
        "shoulder", new String[] { "shoulders", "肩" },
        "wrist", new String[] { "wrists", "手腕" },
        "elbow", new String[] { "elbows", "肘" }
    );
    private static final Map<String, String[]> EQUIPMENT_NAMES = Map.of(
        "barbell", new String[] { "barbell", "杠铃" },
        "rack", new String[] { "rack", "深蹲架" },
        "bench", new String[] { "bench", "卧推凳" },
        "dumbbells", new String[] { "dumbbells", "哑铃" },
        "kettlebell", new String[] { "kettlebell", "壶铃" },
        "cable", new String[] { "cable", "龙门架" },
        "machine", new String[] { "machines", "器械" },
        "pullup_bar", new String[] { "pull-up bar", "单杠" },
        "band", new String[] { "band", "弹力带" }
    );

    private static String named(Map<String, String[]> names, String key, Lang l) {
        String[] n = names.get(key);
        return n == null ? key : l.pick(n[0], n[1]);
    }

    private Outcome proposeAdjustToday(UserProfile profile, LocalDate today, Map<String, Object> args, String traceId) {
        if (planService.currentDetails(profile).isEmpty()) {
            return noPlan();
        }
        Lang l = lang(profile);
        boolean clear = Boolean.TRUE.equals(args.get("clear"));
        DayOverride more;
        try {
            more = TrainingService.checked(
                integer(args.get("minutes")).orElse(null),
                args.get("avoid") instanceof String a ? a : null,
                args.get("unavailable") instanceof List<?> list ? list.stream().map(String::valueOf).toList() : null
            );
        } catch (org.springframework.web.server.ResponseStatusException e) {
            return Outcome.error(e.getReason());
        }
        if (!clear && more.isEmpty()) {
            return Outcome.error("Give minutes, avoid, unavailable, or clear.");
        }
        DayOverride stored = trainingService.overrideOn(profile, today);
        if (clear && stored.isEmpty()) {
            return Outcome.of(Map.of("unchanged", true, "note", "Today's session is already as planned."));
        }
        DayOverride next = clear ? new DayOverride(null, null, null) : stored.plus(more);
        TrainingService.DayView view = trainingService.day(profile, today, next);
        if (!view.training()) {
            return Outcome.error("Today has no session to adjust. To train today anyway, the user can start one from the Train tab.");
        }
        boolean zh = l == Lang.ZH;
        java.util.function.Function<Map<String, String>, String> name = n -> zh ? n.get("zh") : n.get("en");
        List<String> exercises = view.exercises().stream().filter(TrainingService.ExerciseView::planned).map(x -> name.apply(x.name())).toList();
        TrainingService.Adjust adj = view.adjust();

        List<String> lines = new ArrayList<>();
        if (adj == null) {
            lines.add(l.format("Back to the planned session: about %d minutes", "恢复原计划：约 %d 分钟", view.minutes()));
        } else {
            lines.add(l.format("About %d minutes (planned %d)", "约 %d 分钟（原计划 %d 分钟）", view.minutes(), adj.plannedMinutes()));
            if (adj.avoid() != null) {
                lines.add(l.format("Sparing your %s today", "今天避开%s", named(JOINT_NAMES, adj.avoid(), l)));
            }
            if (!adj.unavailable().isEmpty()) {
                lines.add(
                    l.format(
                        "Without: %s",
                        "不用：%s",
                        adj.unavailable().stream().map(e -> named(EQUIPMENT_NAMES, e, l)).collect(Collectors.joining(l.pick(", ", "、")))
                    )
                );
            }
            if (!adj.removed().isEmpty()) {
                lines.add(l.format("Left out: %s", "去掉：%s", adj.removed().stream().map(name).collect(Collectors.joining(l.pick(", ", "、")))));
            }
            if (!adj.added().isEmpty()) {
                lines.add(l.format("In their place: %s", "换上：%s", adj.added().stream().map(name).collect(Collectors.joining(l.pick(", ", "、")))));
            }
            if (adj.avoid() != null) {
                lines.add(
                    l.pick(
                        "If the pain is sharp, swollen, or gets worse as you train, stop and get it checked.",
                        "如果是尖锐的痛、肿，或者越练越疼，就停下来，找专业人士看看。"
                    )
                );
            }
            lines.add(l.pick("Today only: the rest of the week stays as planned.", "只对今天生效，本周其他训练不变。"));
        }

        Map<String, Object> storedArgs = new LinkedHashMap<>();
        storedArgs.put("date", today.toString());
        storedArgs.put("clear", clear);
        storedArgs.put("minutes", more.minutes());
        storedArgs.put("avoid", more.avoid());
        storedArgs.put("unavailable", more.unavailable());
        CoachAction action = save(
            profile,
            "adjust_today",
            CoachAction.PENDING,
            storedArgs,
            preview(clear ? l.pick("Back to today's planned session", "恢复今天的原计划") : l.pick("Adjust today's session", "调整今天的训练"), lines),
            null,
            traceId,
            PROPOSAL_TTL
        );

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("awaitingConfirmation", true);
        result.put("minutes", view.minutes());
        result.put("plannedMinutes", adj == null ? view.minutes() : adj.plannedMinutes());
        result.put("leftOut", adj == null ? List.of() : adj.removed().stream().map(name).toList());
        result.put("added", adj == null ? List.of() : adj.added().stream().map(name).toList());
        result.put("exercises", exercises);
        return new Outcome(result, action, null);
    }

    /** What the user trains with from now on: every session is built from it. */
    private Outcome proposeEquipment(UserProfile profile, Map<String, Object> args, String traceId) {
        Set<String> named = new java.util.TreeSet<>(strings(args.get("equipment")));
        if (!ExerciseLibrary.EQUIPMENT.containsAll(named)) {
            return Outcome.error("equipment must be from " + String.join(", ", ExerciseLibrary.EQUIPMENT) + ".");
        }
        Set<String> before = new java.util.TreeSet<>(trainingService.setupOf(profile).equipment());
        Set<String> after = new java.util.TreeSet<>(before);
        String mode = args.get("mode") instanceof String m ? m : "";
        switch (mode) {
            case "only" -> after = named;
            case "add" -> after.addAll(named);
            case "remove" -> after.removeAll(named);
            case "full_gym" -> after.addAll(ExerciseLibrary.GYM);
            default -> {
                return Outcome.error("mode must be only, add, remove or full_gym.");
            }
        }
        if (after.equals(before) && profile.getEquipment() != null) {
            return Outcome.of(Map.of("unchanged", true, "equipment", after, "note", "The user's sessions are already built from exactly this."));
        }
        Lang l = lang(profile);
        List<String> lines = List.of(
            l.pick("Now: ", "现在：") + equipmentNames(before, l),
            l.pick("From now on: ", "以后：") + equipmentNames(after, l),
            l.pick("Sessions are rebuilt from exercises you can do with it; your logged weights are kept.", "训练会换成用这些器械能做的动作，已记录的重量会保留。")
        );
        CoachAction action = save(
            profile,
            "set_equipment",
            CoachAction.PENDING,
            Map.of("equipment", List.copyOf(after)),
            preview(l.pick("Change your equipment", "更新训练器械"), lines),
            null,
            traceId,
            PROPOSAL_TTL
        );
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("awaitingConfirmation", true);
        result.put("before", before);
        result.put("equipment", after);
        return new Outcome(result, action, null);
    }

    private static String equipmentNames(Set<String> equipment, Lang l) {
        if (equipment.isEmpty()) {
            return l.pick("bodyweight only", "只用自重");
        }
        if (equipment.containsAll(ExerciseLibrary.GYM)) {
            return l.pick("a full gym", "健身房全套器械");
        }
        return equipment.stream().map(e -> named(EQUIPMENT_NAMES, e, l)).collect(Collectors.joining(l.pick(", ", "、")));
    }

    private Outcome proposePreferences(UserProfile profile, Map<String, Object> args, String traceId) {
        List<String> addDislikes = DietaryRestrictions.parseDislikes(String.join(",", strings(args.get("addDislikes"))));
        List<Allergen> addAllergies = DietaryRestrictions.parseAllergies(String.join(",", strings(args.get("addAllergies"))));
        CoachEffort effortArg = CoachEffort.of(args.get("cookingEffort"));
        if (args.get("cookingEffort") != null && effortArg.value() == null) {
            return Outcome.error("cookingEffort must be MINIMAL, SIMPLE or ENTHUSIAST.");
        }

        Set<String> dislikes = new LinkedHashSet<>(DietaryRestrictions.parseDislikes(profile.getFoodDislikes()));
        List<String> newDislikes = addDislikes.stream().filter(dislikes::add).toList();
        Set<Allergen> allergies = new LinkedHashSet<>(DietaryRestrictions.parseAllergies(profile.getAllergies()));
        List<Allergen> newAllergies = addAllergies.stream().filter(allergies::add).toList();
        CoachEffort effort = effortArg.value() != null && effortArg.value() != profile.getCookingEffort() ? effortArg : CoachEffort.NONE;

        Lang l = lang(profile);
        List<String> lines = new ArrayList<>();
        if (!newDislikes.isEmpty()) {
            lines.add(l.pick("Never include: ", "以后不放：") + String.join(l.pick(", ", "、"), newDislikes));
        }
        if (!newAllergies.isEmpty()) {
            lines.add(
                l.pick("Add allergy: ", "新增过敏：") +
                newAllergies.stream().map(a -> allergenName(a, l)).collect(Collectors.joining(l.pick(", ", "、")))
            );
        }
        if (effort.value() != null) {
            lines.add(l.pick("Cooking: ", "做饭：") + effort.label(l));
        }
        if (lines.isEmpty()) {
            return Outcome.of(Map.of("unchanged", true, "note", "The user's preferences already include that."));
        }
        lines.add(l.pick("This week's meals will be generated again to match.", "本周餐单会按此重新生成。"));

        Map<String, Object> stored = new LinkedHashMap<>();
        stored.put("addDislikes", newDislikes);
        stored.put("addAllergies", newAllergies.stream().map(Enum::name).toList());
        stored.put("cookingEffort", effort.value() == null ? null : effort.value().name());
        CoachAction action = save(profile, "update_preferences", CoachAction.PENDING, stored, preview(l.pick("Update your food preferences", "更新饮食偏好"), lines), null, traceId, PROPOSAL_TTL);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("awaitingConfirmation", true);
        result.putAll(stored);
        result.put("replansMeals", true);
        return new Outcome(result, action, null);
    }

    /** Carry out a proposal the user confirmed. The action is updated by the caller. */
    public Applied apply(CoachAction action, UserProfile profile) {
        Map<String, Object> args = map(action.getArgsJson());
        Lang l = lang(profile);
        switch (action.getTool()) {
            case "swap_meal" -> {
                int day = ((Number) args.get("day")).intValue();
                String slot = (String) args.get("slot");
                Object meal = map(action.getPreviewJson()).get("meal");
                if (!(meal instanceof Map<?, ?> m)) {
                    return new Applied(false, l.pick("That suggestion is no longer available. Please ask again.", "这个建议已失效，请再问一次。"), null);
                }
                @SuppressWarnings("unchecked")
                Map<String, Object> newMeal = (Map<String, Object>) m;
                return planService
                    .replaceMeal(profile, day, slot, newMeal)
                    .map(plan -> new Applied(true, l.format("Done. Your %s %s has been replaced.", "好了，%s%s已经换掉。", l.day(day), l.slot(slot)), plan))
                    .orElse(new Applied(false, l.pick("That meal is no longer in your plan, so nothing was changed.", "这餐已经不在计划里了，所以没有改动。"), null));
            }
            case "set_week_constraint" -> {
                WeekConstraint constraint = Boolean.TRUE.equals(args.get("clear"))
                    ? null
                    : new WeekConstraint(integer(args.get("maxSessions")).orElse(null), args.get("avoid") instanceof String s ? s : null, moves(args.get("moves")));
                return planService
                    .applyWeekConstraint(profile, constraint)
                    .map(plan ->
                        new Applied(
                            true,
                            constraint == null
                                ? l.pick("Done. You're back on your normal week.", "好了，已恢复平常的训练周。")
                                : l.pick("Done. This week's training has been adjusted.", "好了，本周训练已调整。"),
                            plan
                        )
                    )
                    .orElse(new Applied(false, l.pick("You don't have a plan yet, so nothing was changed.", "你还没有计划，所以没有改动。"), null));
            }
            case "update_preferences" -> {
                Set<String> dislikes = new LinkedHashSet<>(DietaryRestrictions.parseDislikes(profile.getFoodDislikes()));
                dislikes.addAll(strings(args.get("addDislikes")));
                Set<Allergen> allergies = new LinkedHashSet<>(DietaryRestrictions.parseAllergies(profile.getAllergies()));
                allergies.addAll(DietaryRestrictions.parseAllergies(String.join(",", strings(args.get("addAllergies")))));
                profile.setFoodDislikes(String.join(", ", dislikes));
                profile.setAllergies(allergies.stream().map(Enum::name).collect(Collectors.joining(",")));
                CoachEffort effort = CoachEffort.of(args.get("cookingEffort"));
                if (effort.value() != null) {
                    profile.setCookingEffort(effort.value());
                }
                UserProfile saved = userProfileRepository.save(profile);
                PlanDTO plan = planService.regenerateMeals(saved);
                return new Applied(
                    true,
                    "ok".equals(plan.getMealStatus())
                        ? l.pick("Done. Your preferences are saved and this week's meals have been updated.", "好了，偏好已保存，本周餐单已更新。")
                        : l.pick(
                            "Your preferences are saved, but new meals couldn't be generated right now. You can try again from the Eat tab.",
                            "偏好已保存，但暂时没能生成新餐单，可以稍后在「吃」页面再试。"
                        ),
                    plan
                );
            }
            case "log_checkin" -> {
                action.setUndoJson(applyCheckin(profile, args));
                return new Applied(true, l.pick("Done. Your check-in is saved.", "好了，打卡已保存。"), null);
            }
            case "adjust_today" -> {
                LocalDate date = LocalDate.parse((String) args.get("date"));
                DayOverride more = new DayOverride(
                    integer(args.get("minutes")).orElse(null),
                    args.get("avoid") instanceof String a ? a : null,
                    args.get("unavailable") instanceof List<?> list ? list.stream().map(String::valueOf).toList() : null
                );
                String before = trainingService.adjust(profile, date, more, Boolean.TRUE.equals(args.get("clear")));
                Map<String, Object> undo = new LinkedHashMap<>();
                undo.put("date", date.toString());
                undo.put("before", before);
                action.setUndoJson(json(undo));
                return new Applied(
                    true,
                    Boolean.TRUE.equals(args.get("clear"))
                        ? l.pick("Done. Today's session is back to the plan.", "好了，今天的训练已恢复原计划。")
                        : l.pick("Done. Today's session is adjusted: open Train to start it.", "好了，今天的训练已调整，打开训练页就能开始。"),
                    null
                );
            }
            case "set_equipment" -> {
                Map<String, Object> undo = new LinkedHashMap<>();
                undo.put("before", profile.getEquipment());
                profile.setEquipment(String.join(",", new java.util.TreeSet<>(strings(args.get("equipment")))));
                userProfileRepository.save(profile);
                action.setUndoJson(json(undo));
                return new Applied(true, l.pick("Done. Your sessions now use what you have.", "好了，之后的训练都按你有的器械来排。"), null);
            }
            case "rebalance_today" -> {
                LocalDate date = LocalDate.parse((String) args.get("date"));
                return planRepairService
                    .apply(profile, date, skippedSlots(args))
                    .map(a -> {
                        action.setUndoJson(json(Map.of("date", date.toString())));
                        return new Applied(true, l.pick("Done. The rest of today's meals are adjusted.", "好了，今天剩下的餐已调整。"), a.plan());
                    })
                    .orElse(new Applied(false, l.pick("Today is already on track, so nothing was changed.", "今天已经在目标附近，所以没有改动。"), null));
            }
            default -> {
                return new Applied(false, l.pick("That can't be confirmed.", "这个无法确认。"), null);
            }
        }
    }

    /** Put back what an applied check-in, note or forgotten note changed. */
    public boolean undo(CoachAction action, UserProfile profile) {
        Map<String, Object> undo = map(action.getUndoJson());
        if (undo.isEmpty()) {
            return false;
        }
        switch (action.getTool()) {
            case "log_checkin" -> {
                LocalDate date = LocalDate.parse((String) undo.get("date"));
                Optional<ProgressLog> log = progressLogRepository.findFirstByProfileIdAndLogDateOrderByIdAsc(profile.getId(), date);
                if (Boolean.TRUE.equals(undo.get("existed"))) {
                    log.ifPresent(l -> {
                        l.setWeightKg(decimal(undo.get("weightKg")));
                        l.setWaistCm(decimal(undo.get("waistCm")));
                        l.setCompletedWorkout(Boolean.TRUE.equals(undo.get("completedWorkout")));
                        l.setMood(undo.get("mood") instanceof String m ? m : null);
                        l.setMoodAfterWorkout(undo.get("moodAfterWorkout") instanceof Boolean b ? b : null);
                        progressLogRepository.save(l);
                    });
                } else {
                    log.ifPresent(progressLogRepository::delete);
                }
                BigDecimal weight = decimal(undo.get("profileWeightKg"));
                if (weight != null) {
                    profile.setWeightKg(weight);
                    userProfileRepository.save(profile);
                }
                return true;
            }
            case "adjust_today" -> {
                trainingService.restoreOverride(profile, LocalDate.parse((String) undo.get("date")), undo.get("before") instanceof String b ? b : null);
                return true;
            }
            case "set_equipment" -> {
                profile.setEquipment(undo.get("before") instanceof String b ? b : null);
                userProfileRepository.save(profile);
                return true;
            }
            case "rebalance_today" -> {
                return planRepairService.undo(profile, LocalDate.parse((String) undo.get("date"))).isPresent();
            }
            case "log_food" -> {
                return number(undo.get("foodLogId")).map(Double::longValue).map(id -> foodLogService.deleteOwn(profile, id)).orElse(false);
            }
            case "remember" -> {
                number(undo.get("noteId")).map(Double::longValue).flatMap(id -> noteRepository.findByIdAndProfileId(id, profile.getId())).ifPresent(noteRepository::delete);
                return true;
            }
            case "forget" -> {
                CoachNote note = new CoachNote();
                note.setProfile(profile);
                note.setCategory((String) undo.get("category"));
                note.setContent((String) undo.get("text"));
                note.setCreatedAt(Instant.parse((String) undo.get("createdAt")));
                note.setExpiresAt(undo.get("expiresAt") instanceof String e ? Instant.parse(e) : null);
                noteRepository.save(note);
                return true;
            }
            default -> {
                return false;
            }
        }
    }

    // ------------------------------------------------------------------ helpers

    /** The weekday index of a date in the plan week, which runs Sunday (0) to Saturday (6). */
    public static int dayIndex(LocalDate date) {
        return date.getDayOfWeek().getValue() % 7;
    }

    static LocalDate weekStart(LocalDate date) {
        return date.minusDays(dayIndex(date));
    }

    private static double round2(double v) {
        return Math.round(v * 100) / 100.0;
    }

    static boolean isUnusualWeight(double weight, Double previous) {
        if (weight < MIN_PLAUSIBLE_KG || weight > MAX_PLAUSIBLE_KG) {
            return true;
        }
        return previous != null && Math.abs(weight - previous) > UNUSUAL_WEIGHT_CHANGE_KG;
    }

    /** The latest weigh-in before the given day, or the profile's weight if there is none. */
    private Double previousWeight(UserProfile profile, LocalDate date) {
        List<ProgressLog> logs = progressLogRepository.findAllByProfileIdAndLogDateGreaterThanEqualOrderByLogDateAsc(profile.getId(), date.minusDays(120));
        Double previous = null;
        for (ProgressLog log : logs) {
            if (log.getLogDate().isBefore(date) && log.getWeightKg() != null) {
                previous = log.getWeightKg().doubleValue();
            }
        }
        if (previous == null && profile.getWeightKg() != null) {
            previous = profile.getWeightKg().doubleValue();
        }
        return previous == null ? null : round1(previous);
    }

    /** Consecutive days with a check-in, ending today or yesterday. */
    static int streak(List<ProgressLog> logs, LocalDate today) {
        Set<LocalDate> days = logs.stream().map(ProgressLog::getLogDate).collect(Collectors.toSet());
        LocalDate day = days.contains(today) ? today : today.minusDays(1);
        int count = 0;
        while (days.contains(day)) {
            count++;
            day = day.minusDays(1);
        }
        return count;
    }

    private static int countWorkouts(List<ProgressLog> logs, LocalDate from, LocalDate to) {
        return (int) logs
            .stream()
            .filter(l -> Boolean.TRUE.equals(l.getCompletedWorkout()) && !l.getLogDate().isBefore(from) && !l.getLogDate().isAfter(to))
            .count();
    }

    private static DayTarget dayOf(PlanDetails details, int index) {
        return details.days() == null ? null : details.days().stream().filter(d -> d.day() == index).findFirst().orElse(null);
    }

    private static Map<String, Object> targets(DayTarget day) {
        Map<String, Object> t = new LinkedHashMap<>();
        t.put("calories", day.calories());
        t.put("proteinG", day.proteinG());
        t.put("carbsG", day.carbsG());
        t.put("fatG", day.fatG());
        return t;
    }

    private static Map<String, Object> constraintMap(WeekConstraint constraint) {
        if (constraint == null || constraint.isEmpty()) {
            return null;
        }
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("maxSessions", constraint.maxSessions());
        c.put("avoid", constraint.avoid());
        return c;
    }

    private static Outcome noPlan() {
        return Outcome.error("The user has no plan yet. They can create one on the Eat or Train tab.");
    }

    private static Map<String, Object> preview(String title, List<String> lines) {
        Map<String, Object> preview = new LinkedHashMap<>();
        preview.put("title", title);
        preview.put("lines", lines);
        return preview;
    }

    private static Map<String, Object> checkinPreview(Map<String, Object> checkin, Lang l) {
        LocalDate date = LocalDate.parse((String) checkin.get("date"));
        List<String> parts = new ArrayList<>();
        if (checkin.get("weightKg") instanceof Number w) {
            parts.add(fmt(w.doubleValue()) + " kg");
        }
        if (checkin.get("waistCm") instanceof Number w) {
            parts.add(l.format("waist %s cm", "腰围 %s cm", fmt(w.doubleValue())));
        }
        if (checkin.get("workoutDone") instanceof Boolean done) {
            parts.add(done ? l.pick("workout done", "训练已完成") : l.pick("workout skipped", "没练"));
        }
        if (checkin.get("mood") instanceof String mood) {
            parts.add(
                switch (mood) {
                    case "Energetic" -> l.pick("feeling energetic", "状态不错");
                    case "Tired" -> l.pick("feeling tired", "有点累");
                    case "Stressed" -> l.pick("feeling stressed", "压力大");
                    default -> l.pick("feeling okay", "感觉一般");
                }
            );
        }
        return preview(l.pick("Check-in saved", "已记录"), List.of(l.day(dayIndex(date)) + l.pick(": ", "：") + String.join(l.pick(", ", "，"), parts)));
    }

    private CoachAction save(
        UserProfile profile,
        String tool,
        String status,
        Map<String, Object> args,
        Map<String, Object> preview,
        String undoJson,
        String traceId,
        Duration ttl
    ) {
        if (CoachAction.PENDING.equals(status)) {
            // one proposal waits at a time: a new one replaces the last
            for (CoachAction old : actionRepository.findByProfileIdAndStatus(profile.getId(), CoachAction.PENDING)) {
                old.setStatus(CoachAction.EXPIRED);
                actionRepository.save(old);
            }
        }
        CoachAction action = new CoachAction();
        action.setProfile(profile);
        action.setTool(tool);
        action.setStatus(status);
        action.setArgsJson(json(args));
        action.setPreviewJson(json(preview));
        action.setUndoJson(undoJson);
        action.setTraceId(traceId);
        action.setCreatedAt(Instant.now());
        action.setExpiresAt(Instant.now().plus(ttl));
        return actionRepository.save(action);
    }

    String json(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not write JSON", e);
        }
    }

    Map<String, Object> map(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<Map<String, Object>>() {});
        } catch (JsonProcessingException e) {
            return Map.of();
        }
    }

    private static Optional<Integer> dayArg(Map<String, Object> args) {
        return integer(args.get("day")).filter(d -> d >= 0 && d <= 6);
    }

    private static Optional<String> slotArg(Map<String, Object> args) {
        return args.get("slot") instanceof String s && SLOTS.contains(s) ? Optional.of(s) : Optional.empty();
    }

    private static Optional<LocalDate> dateArg(Object value) {
        if (!(value instanceof String s)) {
            return Optional.empty();
        }
        try {
            return Optional.of(LocalDate.parse(s));
        } catch (DateTimeParseException e) {
            return Optional.empty();
        }
    }

    private static Optional<Integer> integer(Object value) {
        if (value instanceof Number n && n.doubleValue() == Math.rint(n.doubleValue())) {
            return Optional.of(n.intValue());
        }
        return Optional.empty();
    }

    private static Optional<Double> number(Object value) {
        return value instanceof Number n && !(value instanceof Double d && (d.isNaN() || d.isInfinite())) ? Optional.of(n.doubleValue()) : Optional.empty();
    }

    private static BigDecimal decimal(Object value) {
        return value instanceof Number n ? BigDecimal.valueOf(n.doubleValue()) : null;
    }

    private static int positive(Object value, int fallback) {
        return value instanceof Number number && number.doubleValue() > 0 ? (int) Math.round(number.doubleValue()) : fallback;
    }

    private static List<String> strings(Object value) {
        return value instanceof List<?> list ? list.stream().filter(String.class::isInstance).map(String.class::cast).toList() : List.of();
    }

    static double round1(double value) {
        return BigDecimal.valueOf(value).setScale(1, RoundingMode.HALF_UP).doubleValue();
    }

    private static String fmt(double value) {
        return value == Math.rint(value) ? String.valueOf((long) value) : String.valueOf(round1(value));
    }

    static long daysBetween(Instant from, Instant to) {
        return ChronoUnit.DAYS.between(from, to);
    }

    /** A cooking effort named by the model, or none. */
    private record CoachEffort(CookingEffort value) {
        static final CoachEffort NONE = new CoachEffort(null);

        static CoachEffort of(Object value) {
            if (!(value instanceof String s)) {
                return NONE;
            }
            try {
                return new CoachEffort(CookingEffort.valueOf(s));
            } catch (IllegalArgumentException e) {
                return NONE;
            }
        }

        String label(Lang l) {
            return switch (value) {
                case MINIMAL -> l.pick("barely cook", "基本不做饭");
                case SIMPLE -> l.pick("keep it simple", "简单做");
                case ENTHUSIAST -> l.pick("happy to cook", "喜欢下厨");
            };
        }
    }
}
