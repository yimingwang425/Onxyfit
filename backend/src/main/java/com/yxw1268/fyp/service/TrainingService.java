package com.yxw1268.fyp.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yxw1268.fyp.service.billing.BillingService;
import com.yxw1268.fyp.service.training.DayOverride;
import com.yxw1268.fyp.domain.UserProfile;
import com.yxw1268.fyp.domain.WorkoutSet;
import com.yxw1268.fyp.domain.enumeration.ActivityLevel;
import com.yxw1268.fyp.domain.enumeration.MetabolicProfile;
import com.yxw1268.fyp.domain.FoodLog;
import com.yxw1268.fyp.domain.ProgressLog;
import com.yxw1268.fyp.repository.FoodLogRepository;
import com.yxw1268.fyp.repository.ProgressLogRepository;
import com.yxw1268.fyp.repository.UserProfileRepository;
import com.yxw1268.fyp.repository.WorkoutSetRepository;
import com.yxw1268.fyp.service.dto.PlanDTO;
import com.yxw1268.fyp.service.plan.DayTarget;
import com.yxw1268.fyp.service.plan.PlanDetails;
import com.yxw1268.fyp.service.training.Exercise;
import com.yxw1268.fyp.service.training.ExerciseGuides;
import com.yxw1268.fyp.service.training.ExerciseLibrary;
import com.yxw1268.fyp.service.training.ProgramBuilder;
import com.yxw1268.fyp.service.training.ProgramBuilder.Planned;
import com.yxw1268.fyp.service.training.ProgramBuilder.Role;
import com.yxw1268.fyp.service.training.Progression;
import com.yxw1268.fyp.service.training.Progression.LoggedSet;
import com.yxw1268.fyp.service.training.Progression.Target;
import com.yxw1268.fyp.service.training.TrainingSetup;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Training as the user does it: today's session with a suggested load for every exercise, each set
 * logged as it is done, swaps, and a summary at the end. What to lift comes from the deterministic
 * engine ({@link ProgramBuilder}, {@link Progression}); this class only reads and writes what it needs.
 */
@Service
@Transactional
public class TrainingService {

    private static final Logger LOG = LoggerFactory.getLogger(TrainingService.class);

    /** How far back suggestions look; a lift not done for longer starts again from an estimate. */
    static final int HISTORY_DAYS = 120;
    /** How far back a personal best counts. */
    static final int RECORD_DAYS = 365;
    static final int MAX_SETS = 12;

    /** One day's best estimated one-rep max of a lift. */
    public record StrengthPoint(LocalDate date, double e1rmKg) {}

    /**
     * How a lift is going: the best estimated one-rep max of each session.
     *
     * @param changePct change from the first session shown to the latest, in percent
     */
    public record LiftTrend(String exerciseId, Map<String, String> name, List<StrengthPoint> points, double changePct) {}

    /**
     * @param sessions days with at least one set logged, in the period
     * @param sets sets logged in the period
     */
    public record StrengthProgress(int days, int sessions, int sets, String unit, List<LiftTrend> lifts) {}

    // ------------------------------------------------------------------ views

    public record SetView(int setIndex, Double weightKg, Integer reps, Integer seconds, String feel) {}

    /**
     * One exercise of a session, with what to do today.
     *
     * @param load weight, reps or time: what is logged for it
     * @param low the bottom of the rep range, or of the seconds range for timed exercises
     * @param step the smallest real change of load, in the user's unit; null without a load
     * @param weightKg suggested load (per dumbbell when perHand), null without one
     * @param reason why the suggestion is what it is, a code the app words: see {@link Progression}
     * @param done the sets logged today
     * @param planned false for an exercise the user logged that today's plan doesn't have
     * @param settings how the user set it up last time (seat height, grip...), possibly empty
     */
    public record ExerciseView(
        String id,
        Map<String, String> name,
        Map<String, String> cues,
        String pattern,
        String role,
        String load,
        boolean perHand,
        boolean perSide,
        int sets,
        int low,
        int high,
        int restSeconds,
        Double step,
        Double weightKg,
        Integer reps,
        Integer seconds,
        String reason,
        Map<String, Object> params,
        String levelUp,
        List<SetView> done,
        boolean planned,
        Map<String, String> settings,
        List<Progression.Warmup> warmups
    ) {}

    /**
     * @param session FullBody, Upper, Lower, Push, Pull, Legs, or Rest
     * @param unit kg or lb: loads are always sent in kilograms, already on the user's own grid
     * @param completed whether the user finished this session
     */
    public record DayView(
        LocalDate date,
        int day,
        String session,
        boolean training,
        boolean recoveryWeek,
        int minutes,
        String unit,
        boolean completed,
        List<ExerciseView> exercises,
        String dayReason,
        Integer fuelKcal,
        Fuel underFed,
        Adjust adjust
    ) {}

    /**
     * How today's session was adjusted, and what that changed against the plan.
     *
     * @param minutes the time the user said they have, or null
     * @param avoid the joint spared today, or null
     * @param unavailable equipment taken today
     * @param plannedMinutes how long the session as planned would have taken
     * @param removed exercises of the planned session that are not in today's
     * @param added exercises in today's session that were not planned
     */
    public record Adjust(
        Integer minutes,
        String avoid,
        List<String> unavailable,
        int plannedMinutes,
        List<Map<String, String>> removed,
        List<Map<String, String>> added
    ) {}

    /**
     * What kind of day it is for food: a training day or a rest day, and why.
     *
     * @param planned whether the plan has a session today
     * @param why "planned": as the plan says; "skipped": the user isn't training on a planned
     *     day; "extra": the user trained on a day the plan has as rest
     */
    public record DayKind(boolean planned, boolean training, String why) {
        public static final String PLANNED = "planned";
        public static final String SKIPPED = "skipped";
        public static final String EXTRA = "extra";
    }

    /**
     * Too little food lately to ask for a heavier load today.
     *
     * @param kind "kcal": the last two days were both under {@link #UNDERFED_SHARE} of target;
     *     "protein": the last three days averaged under {@link #LOW_PROTEIN_G_PER_KG}
     * @param eatenKcal what was eaten yesterday, for "kcal"
     * @param targetKcal yesterday's target, for "kcal"
     * @param proteinPerKg the average protein per kg of body weight, for "protein"
     */
    public record Fuel(String kind, Integer eatenKcal, Integer targetKcal, Double proteinPerKg) {}

    /** Under this share of the day's calorie target, two days running, is too little to push. */
    static final double UNDERFED_SHARE = 0.65;
    /** Around the protein that keeps muscle while dieting; below it for three days, no heavier loads. */
    static final double LOW_PROTEIN_G_PER_KG = 1.2;
    /** Fewer entries than this and a day's log says too little about what was eaten. */
    static final int MIN_ENTRIES_FOR_A_DAY = 2;

    public record WeekDay(LocalDate date, int day, String session, boolean training, int minutes, List<Map<String, String>> exercises, boolean completed) {}

    public record Week(LocalDate start, int sessions, int completed, List<WeekDay> days, SetupView setup) {}

    public record SetupView(
        boolean configured,
        int days,
        int minutes,
        List<String> equipment,
        int experience,
        List<String> injuries,
        String unit
    ) {}

    public record SetupRequest(Integer days, Integer minutes, List<String> equipment, Integer experience, List<String> injuries, String unit) {}

    /** @param feel how the set felt (see {@link WorkoutSet#getFeel()}); null leaves what was said before */
    public record SetRequest(LocalDate localDate, String exerciseId, Integer setIndex, Double weightKg, Integer reps, Integer seconds, String feel) {
        public SetRequest(LocalDate localDate, String exerciseId, Integer setIndex, Double weightKg, Integer reps, Integer seconds) {
            this(localDate, exerciseId, setIndex, weightKg, reps, seconds, null);
        }
    }

    public record Record(String exerciseId, Map<String, String> name, double weightKg, int reps, double e1rmKg, Double previousE1rmKg) {}

    public record LevelUp(String exerciseId, Map<String, String> from, String nextId, Map<String, String> to) {}

    public record NextTime(String exerciseId, Map<String, String> name, Double weightKg, Integer reps, Integer seconds, String reason) {}

    public record Summary(
        LocalDate date,
        int exercises,
        int sets,
        int reps,
        double volumeKg,
        List<Record> records,
        List<LevelUp> levelUps,
        List<NextTime> nextTime
    ) {}

    // ------------------------------------------------------------------

    private final UserProfileRepository userProfileRepository;
    private final WorkoutSetRepository setRepository;
    private final PlanService planService;
    private final ProgressLogService progressLogService;
    private final ProgressLogRepository progressLogRepository;
    private final FoodLogRepository foodLogRepository;
    private final ObjectMapper objectMapper;
    private final BillingService billingService;

    public TrainingService(
        UserProfileRepository userProfileRepository,
        WorkoutSetRepository setRepository,
        PlanService planService,
        ProgressLogService progressLogService,
        ProgressLogRepository progressLogRepository,
        FoodLogRepository foodLogRepository,
        ObjectMapper objectMapper,
        BillingService billingService
    ) {
        this.billingService = billingService;
        this.userProfileRepository = userProfileRepository;
        this.setRepository = setRepository;
        this.planService = planService;
        this.progressLogService = progressLogService;
        this.progressLogRepository = progressLogRepository;
        this.foodLogRepository = foodLogRepository;
        this.objectMapper = objectMapper;
    }

    /** Whether the next session's targets step up by themselves (Pro) or repeat the last one (free). */
    private boolean autoProgress(UserProfile profile) {
        return profile.getUser() == null || billingService.isPro(profile.getUser().getLogin());
    }

    // ------------------------------------------------------------------ setup

    /** What the user trains with, from their profile, with defaults for whatever isn't set up yet. */
    public TrainingSetup setupOf(UserProfile profile) {
        int days = profile.getTrainingDays() != null ? profile.getTrainingDays() : defaultDays(profile.getActivityLevel());
        Set<String> equipment = profile.getEquipment() == null ? ExerciseLibrary.GYM : codes(profile.getEquipment(), ExerciseLibrary.EQUIPMENT);
        return new TrainingSetup(
            days,
            profile.getSessionMinutes() != null ? profile.getSessionMinutes() : 60,
            equipment,
            profile.getExperience() != null ? profile.getExperience() : 1,
            codes(profile.getInjuries(), ExerciseLibrary.JOINTS),
            swaps(profile),
            profile.getMetabolicProfile() == MetabolicProfile.PROFILE_1,
            profile.getWeightKg() == null ? 70 : profile.getWeightKg().doubleValue(),
            profile.getAge() == null ? 30 : profile.getAge(),
            "lb".equals(profile.getUnitSystem())
        );
    }

    static int defaultDays(ActivityLevel activity) {
        if (activity == null) {
            return 3;
        }
        return switch (activity) {
            case SEDENTARY, LIGHT -> 3;
            case MODERATE -> 4;
            default -> 5;
        };
    }

    @Transactional(readOnly = true)
    public SetupView setup(String login) {
        return setupView(profile(login));
    }

    private SetupView setupView(UserProfile profile) {
        TrainingSetup s = setupOf(profile);
        return new SetupView(
            profile.getEquipment() != null,
            s.days(),
            s.minutes(),
            new ArrayList<>(new TreeSet<>(s.equipment())),
            s.level(),
            new ArrayList<>(new TreeSet<>(s.injuries())),
            s.lb() ? "lb" : "kg"
        );
    }

    /** Change what the user trains with; a change of training days reworks this week's plan. */
    public SetupView updateSetup(String login, SetupRequest request) {
        UserProfile profile = profile(login);
        Integer before = profile.getTrainingDays();
        if (request.days() != null) {
            profile.setTrainingDays(within(request.days(), TrainingSetup.MIN_DAYS, TrainingSetup.MAX_DAYS, "days"));
        }
        if (request.minutes() != null) {
            profile.setSessionMinutes(within(request.minutes(), TrainingSetup.MIN_MINUTES, TrainingSetup.MAX_MINUTES, "minutes"));
        }
        if (request.equipment() != null) {
            profile.setEquipment(join(request.equipment(), ExerciseLibrary.EQUIPMENT, "equipment"));
        } else if (profile.getEquipment() == null) {
            profile.setEquipment(String.join(",", new TreeSet<>(ExerciseLibrary.GYM)));
        }
        if (request.experience() != null) {
            profile.setExperience(within(request.experience(), 1, 3, "experience"));
        }
        if (request.injuries() != null) {
            profile.setInjuries(join(request.injuries(), ExerciseLibrary.JOINTS, "injuries"));
        }
        if (request.unit() != null) {
            if (!Set.of("kg", "lb").contains(request.unit())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "unit must be kg or lb.");
            }
            profile.setUnitSystem(request.unit());
        }
        userProfileRepository.save(profile);
        Integer after = profile.getTrainingDays();
        if (after != null && !after.equals(before)) {
            planService.refreshTraining(profile);
        }
        return setupView(profile);
    }

    // ------------------------------------------------------------------ today and the week

    @Transactional(readOnly = true)
    public DayView day(String login, LocalDate clientDate) {
        UserProfile profile = profile(login);
        return day(profile, date(clientDate));
    }

    @Transactional(readOnly = true)
    public DayView day(UserProfile profile, LocalDate date) {
        return day(profile, date, null);
    }

    /**
     * @param override what to show the day with instead of what is stored for it (for a preview), or null
     */
    @Transactional(readOnly = true)
    public DayView day(UserProfile profile, LocalDate date, DayOverride override) {
        TrainingSetup setup = setupOf(profile);
        DayOverride adjusted = override != null ? override : overrideOn(profile, date);
        Optional<PlanDetails> details = planService.currentDetails(profile);
        String unit = setup.lb() ? "lb" : "kg";
        boolean completed = completedOn(profile, date);
        List<WorkoutSet> today = setRepository.findByProfileIdAndLogDateOrderByIdAsc(profile.getId(), date);
        Map<String, Map<String, String>> settings = settingsOf(profile);
        if (details.isEmpty() || details.orElseThrow().days() == null) {
            return new DayView(
                date,
                dayIndex(date),
                ProgramBuilder.REST,
                false,
                false,
                0,
                unit,
                completed,
                extras(List.of(), today, setup.lb(), settings),
                DayKind.PLANNED,
                null,
                null,
                null
            );
        }
        PlanDetails plan = details.orElseThrow();
        String[] schedule = schedule(plan);
        int index = dayIndex(date);
        String type = schedule[index];
        DayKind kind = dayKind(profile, date, plan);
        Integer fuelKcal = fuelKcal(plan);
        if (!ProgramBuilder.isSession(type)) {
            return new DayView(
                date,
                index,
                type,
                false,
                plan.recoveryWeek(),
                0,
                unit,
                completed,
                extras(List.of(), today, setup.lb(), settings),
                kind.why(),
                fuelKcal,
                null,
                null
            );
        }
        Fuel fuel = underFed(profile, date, plan);
        int occurrence = ProgramBuilder.occurrence(schedule, index);
        List<Planned> planned = ProgramBuilder.session(type, occurrence, setup.forDay(adjusted), intensity(profile));
        Adjust adjust = null;
        if (!adjusted.isEmpty()) {
            List<Planned> asPlanned = ProgramBuilder.session(type, occurrence, setup, intensity(profile));
            Set<String> todayIds = new HashSet<>(ids(planned));
            Set<String> plannedIds = new HashSet<>(ids(asPlanned));
            adjust = new Adjust(
                adjusted.minutes(),
                adjusted.avoid(),
                adjusted.unavailable(),
                ProgramBuilder.minutes(asPlanned),
                asPlanned.stream().map(Planned::exercise).filter(e -> !todayIds.contains(e.id())).map(Exercise::name).toList(),
                planned.stream().map(Planned::exercise).filter(e -> !plannedIds.contains(e.id())).map(Exercise::name).toList()
            );
        }
        Map<String, List<LoggedSet>> history = history(profile, ids(planned), date, HISTORY_DAYS);
        boolean autoProgress = autoProgress(profile);
        List<ExerciseView> exercises = new ArrayList<>();
        // warm up the first heavy lift of each half of the body: what follows is already warm
        boolean upperWarm = false;
        boolean lowerWarm = false;
        for (Planned p : planned) {
            Exercise e = p.exercise();
            Target target = Progression.next(p, history.getOrDefault(e.id(), List.of()), setup, plan.recoveryWeek(), fuel != null, autoProgress);
            List<Progression.Warmup> warmups = List.of();
            if (!(e.lowerBody() ? lowerWarm : upperWarm)) {
                warmups = Progression.warmups(e, target.weightKg(), setup.lb());
                if (!warmups.isEmpty()) {
                    if (e.lowerBody()) lowerWarm = true;
                    else upperWarm = true;
                }
            }
            exercises.add(view(p, target, done(today, e.id()), true, setup.lb(), settings, warmups));
        }
        exercises.addAll(extras(exercises, today, setup.lb(), settings));
        return new DayView(
            date,
            index,
            type,
            true,
            plan.recoveryWeek(),
            ProgramBuilder.minutes(planned),
            unit,
            completed,
            exercises,
            kind.why(),
            fuelKcal,
            fuel,
            adjust
        );
    }

    // ------------------------------------------------------------------ adjusting one day

    /** What is stored for a day: how its session was adjusted, or nothing. */
    public DayOverride overrideOn(UserProfile profile, LocalDate date) {
        return progressLogRepository
            .findFirstByProfileIdAndLogDateOrderByIdAsc(profile.getId(), date)
            .map(ProgressLog::getDayOverride)
            .filter(json -> !json.isBlank())
            .map(json -> {
                try {
                    return objectMapper.readValue(json, DayOverride.class);
                } catch (Exception e) {
                    return null;
                }
            })
            .orElse(new DayOverride(null, null, null));
    }

    /**
     * Check a request to adjust a day: a time of at least {@link DayOverride#MIN_MINUTES}, a joint
     * and equipment the library knows. Throws 400 otherwise.
     */
    public static DayOverride checked(Integer minutes, String avoid, List<String> unavailable) {
        if (minutes != null && (minutes < DayOverride.MIN_MINUTES || minutes > TrainingSetup.MAX_MINUTES)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "minutes must be 10 to 120.");
        }
        if (avoid != null && !ExerciseLibrary.JOINTS.contains(avoid)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "avoid must be one of " + ExerciseLibrary.JOINTS + ".");
        }
        if (unavailable != null && !ExerciseLibrary.EQUIPMENT.containsAll(unavailable)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "unavailable must be from " + ExerciseLibrary.EQUIPMENT + ".");
        }
        return new DayOverride(minutes, avoid, unavailable);
    }

    /** The day's adjustment with this request added to it, as it would be stored. */
    public DayOverride merged(UserProfile profile, LocalDate date, DayOverride more) {
        return overrideOn(profile, date).plus(more);
    }

    /**
     * Adjust a day's session (add to what was already adjusted), or with clear go back to the plan.
     * Only a day with a session can be adjusted.
     *
     * @return the JSON stored before, to put back on undo
     */
    public String adjust(UserProfile profile, LocalDate date, DayOverride more, boolean clear) {
        ProgressLog log = progressLogRepository
            .findFirstByProfileIdAndLogDateOrderByIdAsc(profile.getId(), date)
            .orElseGet(() -> {
                ProgressLog created = new ProgressLog();
                created.setProfile(profile);
                created.setLogDate(date);
                created.setCompletedWorkout(false);
                created.setCreatedAt(Instant.now());
                return created;
            });
        String before = log.getDayOverride();
        DayOverride next = clear ? null : overrideOn(profile, date).plus(more);
        try {
            log.setDayOverride(next == null || next.isEmpty() ? null : objectMapper.writeValueAsString(next));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        progressLogRepository.save(log);
        return before;
    }

    /** Put back what a day's adjustment was before. */
    public void restoreOverride(UserProfile profile, LocalDate date, String json) {
        progressLogRepository
            .findFirstByProfileIdAndLogDateOrderByIdAsc(profile.getId(), date)
            .ifPresent(log -> {
                log.setDayOverride(json);
                progressLogRepository.save(log);
            });
    }

    /** The user's own adjust request from the training page. */
    public DayView adjust(String login, LocalDate clientDate, Integer minutes, String avoid, List<String> unavailable, boolean clear) {
        UserProfile profile = profile(login);
        LocalDate date = date(clientDate);
        DayOverride more = checked(minutes, avoid, unavailable);
        if (!clear && more.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Give minutes, avoid, unavailable or clear.");
        }
        if (!clear && !day(profile, date).training()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "There is no session to adjust today.");
        }
        adjust(profile, date, more, clear);
        return day(profile, date);
    }

    // ------------------------------------------------------------------ food and training, day by day

    /** Whether today counts as a training day for food, given what the user did and said. */
    @Transactional(readOnly = true)
    public DayKind dayKind(UserProfile profile, LocalDate date) {
        return planService
            .currentDetails(profile)
            .filter(d -> d.days() != null)
            .map(d -> dayKind(profile, date, d))
            .orElse(new DayKind(false, false, DayKind.PLANNED));
    }

    DayKind dayKind(UserProfile profile, LocalDate date, PlanDetails plan) {
        boolean planned = ProgramBuilder.isSession(schedule(plan)[dayIndex(date)]);
        Optional<ProgressLog> log = progressLogRepository.findFirstByProfileIdAndLogDateOrderByIdAsc(profile.getId(), date);
        boolean trained =
            log.map(l -> Boolean.TRUE.equals(l.getCompletedWorkout())).orElse(false) ||
            !setRepository.findByProfileIdAndLogDateOrderByIdAsc(profile.getId(), date).isEmpty();
        if (trained) {
            return new DayKind(planned, true, planned ? DayKind.PLANNED : DayKind.EXTRA);
        }
        if (planned && log.map(l -> Boolean.TRUE.equals(l.getWorkoutSkipped())).orElse(false)) {
            return new DayKind(true, false, DayKind.SKIPPED);
        }
        return new DayKind(planned, planned, DayKind.PLANNED);
    }

    /**
     * The plan's targets for a day of the week as a training or a rest day. A day the user
     * trained on although the plan rests (or the other way round) takes the targets of a day of
     * the other kind; with no such day in the plan, the planned targets stand.
     */
    public static Optional<DayTarget> targetFor(PlanDetails plan, int dayIndex, boolean training) {
        if (plan.days() == null) {
            return Optional.empty();
        }
        Optional<DayTarget> planned = plan.days().stream().filter(t -> t.day() == dayIndex).findFirst();
        if (planned.isPresent() && planned.orElseThrow().training() == training) {
            return planned;
        }
        return plan.days().stream().filter(t -> t.training() == training).findFirst().or(() -> planned);
    }

    /** How many more calories a training day has than a rest day, or null when the plan has no such pair. */
    static Integer fuelKcal(PlanDetails plan) {
        if (plan.days() == null) {
            return null;
        }
        Optional<DayTarget> training = plan.days().stream().filter(DayTarget::training).findFirst();
        Optional<DayTarget> rest = plan.days().stream().filter(t -> !t.training()).findFirst();
        return training.isPresent() && rest.isPresent() ? training.orElseThrow().calories() - rest.orElseThrow().calories() : null;
    }

    /**
     * Too little food lately to push today, judged only from days the user actually logged: the
     * last two days both under {@link #UNDERFED_SHARE} of their calorie target, or the last three
     * days averaging under {@link #LOW_PROTEIN_G_PER_KG} of protein. Null when neither holds or
     * there is too little logged to say.
     */
    Fuel underFed(UserProfile profile, LocalDate date, PlanDetails plan) {
        List<List<FoodLog>> days = new ArrayList<>();
        for (int back = 1; back <= 3; back++) {
            List<FoodLog> logs = foodLogRepository.findByProfileIdAndLogDateOrderByCreatedAtAscIdAsc(profile.getId(), date.minusDays(back));
            if (logs.size() < MIN_ENTRIES_FOR_A_DAY) {
                break;
            }
            days.add(logs);
        }
        if (days.size() >= 2) {
            int[] eaten = new int[2];
            int[] target = new int[2];
            for (int i = 0; i < 2; i++) {
                LocalDate d = date.minusDays(i + 1);
                eaten[i] = days.get(i).stream().mapToInt(l -> l.getKcal() == null ? 0 : l.getKcal()).sum();
                target[i] = targetFor(plan, dayIndex(d), dayKind(profile, d, plan).training()).map(DayTarget::calories).orElse(0);
            }
            if (target[0] > 0 && target[1] > 0 && eaten[0] < UNDERFED_SHARE * target[0] && eaten[1] < UNDERFED_SHARE * target[1]) {
                return new Fuel("kcal", eaten[0], target[0], null);
            }
        }
        double weight = profile.getWeightKg() == null ? 0 : profile.getWeightKg().doubleValue();
        if (days.size() == 3 && weight > 0) {
            double protein = days.stream().flatMap(List::stream).mapToDouble(l -> l.getProteinG() == null ? 0 : l.getProteinG()).sum() / 3;
            double perKg = protein / weight;
            if (perKg < LOW_PROTEIN_G_PER_KG) {
                return new Fuel("protein", null, null, Math.round(perKg * 10) / 10.0);
            }
        }
        return null;
    }

    /**
     * The user isn't training today after all (or is again): today's food targets become a rest
     * day's (or a training day's again). Only a day the plan has a session on can be skipped.
     */
    public DayView skip(String login, LocalDate clientDate, boolean skipped) {
        UserProfile profile = profile(login);
        LocalDate date = date(clientDate);
        ProgressLog log = progressLogRepository
            .findFirstByProfileIdAndLogDateOrderByIdAsc(profile.getId(), date)
            .orElseGet(() -> {
                ProgressLog created = new ProgressLog();
                created.setProfile(profile);
                created.setLogDate(date);
                created.setCompletedWorkout(false);
                created.setCreatedAt(Instant.now());
                return created;
            });
        log.setWorkoutSkipped(skipped ? Boolean.TRUE : null);
        progressLogRepository.save(log);
        return day(profile, date);
    }

    @Transactional(readOnly = true)
    public Week week(String login, LocalDate clientDate) {
        UserProfile profile = profile(login);
        LocalDate date = date(clientDate);
        LocalDate start = date.minusDays(dayIndex(date));
        TrainingSetup setup = setupOf(profile);
        Optional<PlanDetails> details = planService.currentDetails(profile);
        String[] schedule = details.map(TrainingService::schedule).orElse(ProgramBuilder.schedule(setup.days()));
        double intensity = intensity(profile);
        Set<LocalDate> logged = setRepository
            .findByProfileIdAndLogDateBetweenOrderByLogDateAscIdAsc(profile.getId(), start, start.plusDays(6))
            .stream()
            .map(WorkoutSet::getLogDate)
            .collect(Collectors.toSet());
        Set<LocalDate> checkedIn = progressLogService
            .findSince(profile.getId(), start)
            .stream()
            .filter(l -> Boolean.TRUE.equals(l.getCompletedWorkout()) && !l.getLogDate().isAfter(start.plusDays(6)))
            .map(l -> l.getLogDate())
            .collect(Collectors.toSet());
        List<WeekDay> days = new ArrayList<>();
        int sessions = 0;
        int completed = 0;
        for (int d = 0; d < 7; d++) {
            LocalDate day = start.plusDays(d);
            String type = schedule[d];
            boolean training = ProgramBuilder.isSession(type);
            List<Planned> planned = training ? ProgramBuilder.session(type, ProgramBuilder.occurrence(schedule, d), setup, intensity) : List.of();
            boolean done = checkedIn.contains(day) || logged.contains(day);
            if (training) {
                sessions++;
                if (done) completed++;
            }
            days.add(
                new WeekDay(
                    day,
                    d,
                    type,
                    training,
                    ProgramBuilder.minutes(planned),
                    planned.stream().map(p -> p.exercise().name()).toList(),
                    done
                )
            );
        }
        return new Week(start, sessions, completed, days, setupView(profile));
    }

    // ------------------------------------------------------------------ logging

    /** Log a set, or correct one already logged (same day, exercise and set number). */
    public SetView logSet(String login, SetRequest request) {
        UserProfile profile = profile(login);
        LocalDate date = date(request.localDate());
        Exercise e = ExerciseLibrary.find(request.exerciseId() == null ? "" : request.exerciseId())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown exercise."));
        int index = within(request.setIndex() == null ? 0 : request.setIndex(), 0, MAX_SETS - 1, "setIndex");
        Double weight = null;
        Integer reps = null;
        Integer seconds = null;
        if (e.timed()) {
            seconds = within(request.seconds(), 1, 600, "seconds");
        } else {
            reps = within(request.reps(), 0, 100, "reps");
            if (request.weightKg() != null) {
                if (request.weightKg() < 0 || request.weightKg() > 500 || request.weightKg().isNaN()) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "weightKg must be between 0 and 500.");
                }
                weight = Math.round(request.weightKg() * 1000) / 1000.0;
            }
        }
        WorkoutSet set = setRepository
            .findByProfileIdAndLogDateAndExerciseIdAndSetIndex(profile.getId(), date, e.id(), index)
            .orElseGet(() -> {
                WorkoutSet created = new WorkoutSet();
                created.setProfile(profile);
                created.setLogDate(date);
                created.setExerciseId(e.id());
                created.setSetIndex(index);
                return created;
            });
        set.setWeightKg(weight);
        set.setReps(reps);
        set.setSeconds(seconds);
        if (request.feel() != null) {
            set.setFeel(feel(request.feel()));
        }
        set.setCreatedAt(Instant.now());
        setRepository.save(set);
        return new SetView(index, weight, reps, seconds, set.getFeel());
    }

    public void deleteSet(String login, LocalDate clientDate, String exerciseId, int setIndex) {
        UserProfile profile = profile(login);
        setRepository
            .findByProfileIdAndLogDateAndExerciseIdAndSetIndex(profile.getId(), date(clientDate), exerciseId, setIndex)
            .ifPresent(setRepository::delete);
    }

    /**
     * The session is done: mark the day's workout complete for the plan's weekly adaptation, move
     * mastered bodyweight exercises on to their harder version, and sum up with personal bests and
     * what next time asks for.
     */
    public Summary finish(String login, LocalDate clientDate) {
        UserProfile profile = profile(login);
        LocalDate date = date(clientDate);
        List<WorkoutSet> today = setRepository.findByProfileIdAndLogDateOrderByIdAsc(profile.getId(), date);
        progressLogService.checkIn(profile, date, null, true, null);

        TrainingSetup setup = setupOf(profile);
        DayView view = day(profile, date);
        Set<String> ids = new LinkedHashSet<>();
        today.forEach(s -> ids.add(s.getExerciseId()));
        Map<String, List<LoggedSet>> earlier = history(profile, ids, date, RECORD_DAYS);

        List<Record> records = new ArrayList<>();
        List<LevelUp> levelUps = new ArrayList<>();
        List<NextTime> next = new ArrayList<>();
        int sets = 0;
        int reps = 0;
        double volume = 0;
        Map<String, String> newSwaps = new LinkedHashMap<>(setup.swaps());
        boolean autoProgress = autoProgress(profile);
        for (String id : ids) {
            Exercise e = ExerciseLibrary.find(id).orElse(null);
            if (e == null) {
                continue;
            }
            List<WorkoutSet> mine = today.stream().filter(s -> s.getExerciseId().equals(id)).toList();
            sets += mine.size();
            for (WorkoutSet s : mine) {
                int r = s.getReps() == null ? 0 : s.getReps();
                reps += r;
                if (s.getWeightKg() != null) volume += s.getWeightKg() * r * (e.perHand() ? 2 : 1);
            }
            if (e.weighted()) {
                best(mine).ifPresent(top -> {
                    double previous = earlier
                        .getOrDefault(id, List.of())
                        .stream()
                        .filter(s -> s.weightKg() != null && s.reps() != null && s.reps() > 0)
                        .mapToDouble(s -> Progression.e1rm(s.weightKg(), s.reps()))
                        .max()
                        .orElse(0);
                    double e1rm = Progression.e1rm(top.getWeightKg(), top.getReps());
                    // the first time isn't a record; after that, beating the best by a little is
                    if (previous > 0 && e1rm > previous * 1.005) {
                        records.add(new Record(id, e.name(), top.getWeightKg(), top.getReps(), round1(e1rm), round1(previous)));
                    }
                });
            }
            Planned planned = view
                .exercises()
                .stream()
                .filter(x -> x.id().equals(id))
                .findFirst()
                .map(x -> new Planned(e, Role.valueOf(x.role()), x.sets(), x.low(), x.high(), x.restSeconds()))
                .orElseGet(() -> ProgramBuilder.plan(e, Role.SECONDARY, setup, intensity(profile)));
            List<LoggedSet> withToday = new ArrayList<>(earlier.getOrDefault(id, List.of()));
            mine.forEach(s -> withToday.add(logged(s)));
            Target t = Progression.next(planned, withToday, setup, false, false, autoProgress);
            next.add(new NextTime(id, e.name(), t.weightKg(), t.reps(), t.seconds(), t.reason()));
            if (t.levelUp() != null) {
                Exercise harder = ExerciseLibrary.find(t.levelUp()).orElse(null);
                if (harder != null && setup.canDo(harder)) {
                    applySwap(newSwaps, id, harder.id());
                    levelUps.add(new LevelUp(id, e.name(), harder.id(), harder.name()));
                }
            }
        }
        if (!newSwaps.equals(setup.swaps())) {
            saveSwaps(profile, newSwaps);
        }
        return new Summary(date, ids.size(), sets, reps, Math.round(volume), records, levelUps, next);
    }

    // ------------------------------------------------------------------ progress

    static final int MAX_LIFTS_SHOWN = 6;

    /**
     * Strength over the last weeks, lift by lift: the weighted exercises done on at least two
     * days, most often done first. Bodyweight and timed exercises have no load to trend.
     */
    @Transactional(readOnly = true)
    public StrengthProgress progress(String login, LocalDate clientDate, int days) {
        UserProfile profile = profile(login);
        LocalDate today = date(clientDate);
        int span = Math.max(7, Math.min(365, days));
        List<WorkoutSet> sets = setRepository.findByProfileIdAndLogDateBetweenOrderByLogDateAscIdAsc(profile.getId(), today.minusDays(span - 1L), today);
        Map<String, java.util.TreeMap<LocalDate, Double>> best = new HashMap<>();
        for (WorkoutSet s : sets) {
            Exercise e = ExerciseLibrary.find(s.getExerciseId()).orElse(null);
            if (e == null || !e.weighted() || s.getWeightKg() == null || s.getWeightKg() <= 0 || s.getReps() == null || s.getReps() <= 0) {
                continue;
            }
            double e1rm = Progression.e1rm(s.getWeightKg(), s.getReps());
            best.computeIfAbsent(e.id(), k -> new java.util.TreeMap<>()).merge(s.getLogDate(), e1rm, Math::max);
        }
        List<LiftTrend> lifts = best
            .entrySet()
            .stream()
            .filter(en -> en.getValue().size() >= 2)
            .sorted((a, b) -> b.getValue().size() != a.getValue().size() ? b.getValue().size() - a.getValue().size() : a.getKey().compareTo(b.getKey()))
            .limit(MAX_LIFTS_SHOWN)
            .map(en -> {
                List<StrengthPoint> points = en.getValue().entrySet().stream().map(p -> new StrengthPoint(p.getKey(), round1(p.getValue()))).toList();
                double first = en.getValue().firstEntry().getValue();
                double last = en.getValue().lastEntry().getValue();
                return new LiftTrend(en.getKey(), ExerciseLibrary.get(en.getKey()).name(), points, round1(100 * (last - first) / first));
            })
            .toList();
        int sessions = (int) sets.stream().map(WorkoutSet::getLogDate).distinct().count();
        return new StrengthProgress(span, sessions, sets.size(), setupOf(profile).lb() ? "lb" : "kg", lifts);
    }

    // ------------------------------------------------------------------ swaps

    @Transactional(readOnly = true)
    public List<Map<String, Object>> alternatives(String login, String exerciseId) {
        return alternatives(login, exerciseId, null);
    }

    /** @param avoid a joint that hurt on this exercise: only alternatives that spare it, or null */
    public List<Map<String, Object>> alternatives(String login, String exerciseId, String avoid) {
        UserProfile profile = profile(login);
        Exercise e = ExerciseLibrary.find(exerciseId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown exercise."));
        TrainingSetup setup = setupOf(profile);
        return ProgramBuilder.alternatives(e, setup)
            .stream()
            .filter(o -> avoid == null || o.joints() == null || !o.joints().contains(avoid))
            .map(o -> brief(o, setup))
            .toList();
    }

    /** Where it hurt, for a set that hurt: the joints a user can name, or anywhere else. */
    public static final Set<String> PAIN_PLACES = Set.of("knee", "lower_back", "shoulder", "wrist", "elbow", "neck", "hip", "other");

    /** A set's feel, checked: "target", "elsewhere:<place>" or "pain:<place>"; "" clears it. */
    static String feel(String value) {
        if (value.isEmpty()) {
            return null;
        }
        if ("target".equals(value)) {
            return value;
        }
        if (value.startsWith("elsewhere:") && ExerciseGuides.PLACES.contains(value.substring("elsewhere:".length()))) {
            return value;
        }
        if (value.startsWith("pain:") && PAIN_PLACES.contains(value.substring("pain:".length()))) {
            return value;
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "feel must be target, elsewhere:<place> or pain:<place>.");
    }

    // ------------------------------------------------------------------ guides and settings

    /** The guides of the given exercises (all of them when ids is empty). */
    public Map<String, ExerciseGuides.Guide> guides(List<String> ids) {
        if (ids == null || ids.isEmpty()) {
            return ExerciseGuides.all();
        }
        Map<String, ExerciseGuides.Guide> out = new LinkedHashMap<>();
        ids.stream().limit(80).forEach(id -> ExerciseGuides.of(id).ifPresent(g -> out.put(id, g)));
        return out;
    }

    /** How the user sets up each exercise: {"lat_pulldown": {"seat": "4"}}. */
    Map<String, Map<String, String>> settingsOf(UserProfile profile) {
        if (profile.getExerciseSettings() == null || profile.getExerciseSettings().isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(profile.getExerciseSettings(), new TypeReference<Map<String, Map<String, String>>>() {});
        } catch (Exception e) {
            LOG.warn("Unreadable exercise settings of profile {}", profile.getId());
            return Map.of();
        }
    }

    static final int MAX_SETTING_LENGTH = 24;

    /**
     * Remember how the user sets up an exercise, replacing what was there. Only the settings its
     * guide names are kept; an empty value forgets one.
     */
    public Map<String, String> saveSettings(String login, String exerciseId, Map<String, String> values) {
        UserProfile profile = profile(login);
        ExerciseGuides.Guide guide = ExerciseGuides.of(exerciseId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown exercise."));
        Map<String, String> kept = new LinkedHashMap<>();
        for (String key : guide.settings()) {
            String v = values == null ? null : values.get(key);
            if (v != null && !v.isBlank()) {
                String trimmed = v.strip();
                if (trimmed.length() > MAX_SETTING_LENGTH) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A setting is at most " + MAX_SETTING_LENGTH + " characters.");
                }
                kept.put(key, trimmed);
            }
        }
        Map<String, Map<String, String>> all = new LinkedHashMap<>(settingsOf(profile));
        if (kept.isEmpty()) {
            all.remove(exerciseId);
        } else {
            all.put(exerciseId, kept);
        }
        try {
            profile.setExerciseSettings(all.isEmpty() ? null : objectMapper.writeValueAsString(all));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        userProfileRepository.save(profile);
        return kept;
    }

    /** From now on, this exercise is replaced by that one wherever the plan has it. */
    public DayView swap(String login, LocalDate clientDate, String fromId, String toId) {
        UserProfile profile = profile(login);
        Exercise from = ExerciseLibrary.find(fromId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown exercise."));
        Exercise to = ExerciseLibrary.find(toId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown exercise."));
        TrainingSetup setup = setupOf(profile);
        boolean allowed = ProgramBuilder.alternatives(from, setup).stream().anyMatch(o -> o.id().equals(to.id())) || root(setup.swaps(), from.id()).equals(to.id());
        if (!allowed) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "That exercise can't replace this one.");
        }
        Map<String, String> swaps = new LinkedHashMap<>(setup.swaps());
        applySwap(swaps, from.id(), to.id());
        saveSwaps(profile, swaps);
        return day(profile, date(clientDate));
    }

    /**
     * Record that {@code from} (as the plan shows it now) is replaced by {@code to}. Swaps are kept
     * flat, from the exercise the library picked to the one the user does, so going back to the
     * original removes the swap rather than making a loop.
     */
    static void applySwap(Map<String, String> swaps, String from, String to) {
        String root = root(swaps, from);
        swaps.remove(root);
        swaps.remove(from);
        if (!root.equals(to)) {
            swaps.put(root, to);
        }
    }

    /** The exercise the library picked that the user's swaps turned into this one. */
    static String root(Map<String, String> swaps, String id) {
        String current = id;
        for (int hops = 0; hops < 5; hops++) {
            String finalCurrent = current;
            Optional<String> parent = swaps.entrySet().stream().filter(en -> en.getValue().equals(finalCurrent)).map(Map.Entry::getKey).findFirst();
            if (parent.isEmpty() || parent.orElseThrow().equals(id)) {
                break;
            }
            current = parent.orElseThrow();
        }
        return current;
    }

    // ------------------------------------------------------------------ for the coach

    /** Today's session for the coach to talk about, in plain values. */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> exercisesForCoach(UserProfile profile, LocalDate date, boolean zh) {
        DayView view = day(profile, date);
        List<Map<String, Object>> out = new ArrayList<>();
        for (ExerciseView x : view.exercises()) {
            if (!x.planned()) continue;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", zh ? x.name().get("zh") : x.name().get("en"));
            m.put("sets", x.sets());
            m.put(x.load().equals(Exercise.TIME) ? "seconds" : "reps", x.low() + "-" + x.high());
            if (x.weightKg() != null) {
                m.put("weightKg", x.weightKg());
            }
            out.add(m);
        }
        return out;
    }

    /** The names of a session's exercises, for the week view in the coach. */
    @Transactional(readOnly = true)
    public List<String> exerciseNames(UserProfile profile, String[] schedule, int day, boolean zh) {
        if (!ProgramBuilder.isSession(schedule[day])) {
            return List.of();
        }
        return ProgramBuilder.session(schedule[day], ProgramBuilder.occurrence(schedule, day), setupOf(profile), intensity(profile))
            .stream()
            .map(p -> zh ? p.exercise().name().get("zh") : p.exercise().name().get("en"))
            .toList();
    }

    public void deleteAllOf(Long profileId) {
        setRepository.deleteAllByProfileId(profileId);
    }

    // ------------------------------------------------------------------ helpers

    /** The plan's session types by day, Sunday first. */
    public static String[] schedule(PlanDetails details) {
        String[] schedule = new String[7];
        Arrays.fill(schedule, ProgramBuilder.REST);
        if (details.days() != null) {
            for (DayTarget d : details.days()) {
                if (d.day() >= 0 && d.day() < 7) {
                    schedule[d.day()] = d.session() == null ? ProgramBuilder.REST : d.session();
                }
            }
        }
        return schedule;
    }

    private double intensity(UserProfile profile) {
        return planService.currentPlan(profile).map(PlanDTO::getWorkoutIntensity).map(BigDecimal::doubleValue).orElse(0.5);
    }

    /** The user trained that day: checked the workout in, or logged sets. */
    @Transactional(readOnly = true)
    public boolean trainedOn(UserProfile profile, LocalDate date) {
        return completedOn(profile, date) || !setRepository.findByProfileIdAndLogDateOrderByIdAsc(profile.getId(), date).isEmpty();
    }

    private boolean completedOn(UserProfile profile, LocalDate date) {
        return progressLogService
            .findSince(profile.getId(), date)
            .stream()
            .anyMatch(l -> date.equals(l.getLogDate()) && Boolean.TRUE.equals(l.getCompletedWorkout()));
    }

    private Map<String, List<LoggedSet>> history(UserProfile profile, Set<String> ids, LocalDate before, int days) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        Map<String, List<LoggedSet>> byExercise = new HashMap<>();
        for (WorkoutSet s : setRepository.findHistory(profile.getId(), ids, before.minusDays(days), before)) {
            byExercise.computeIfAbsent(s.getExerciseId(), k -> new ArrayList<>()).add(logged(s));
        }
        return byExercise;
    }

    private static LoggedSet logged(WorkoutSet s) {
        return new LoggedSet(s.getLogDate(), s.getSetIndex(), s.getWeightKg(), s.getReps(), s.getSeconds(), s.hurt());
    }

    private static Set<String> ids(List<Planned> planned) {
        Set<String> ids = new LinkedHashSet<>();
        planned.forEach(p -> ids.add(p.exercise().id()));
        return ids;
    }

    private static List<SetView> done(List<WorkoutSet> today, String exerciseId) {
        return today
            .stream()
            .filter(s -> s.getExerciseId().equals(exerciseId))
            .sorted((a, b) -> Integer.compare(a.getSetIndex(), b.getSetIndex()))
            .map(s -> new SetView(s.getSetIndex(), s.getWeightKg(), s.getReps(), s.getSeconds(), s.getFeel()))
            .toList();
    }

    /** Exercises logged today that the plan doesn't have, e.g. done instead of a planned one. */
    private static List<ExerciseView> extras(List<ExerciseView> planned, List<WorkoutSet> today, boolean lb, Map<String, Map<String, String>> settings) {
        Set<String> known = new HashSet<>();
        planned.forEach(x -> known.add(x.id()));
        List<ExerciseView> extra = new ArrayList<>();
        for (WorkoutSet s : today) {
            if (known.add(s.getExerciseId())) {
                ExerciseLibrary.find(s.getExerciseId()).ifPresent(e -> {
                    List<SetView> done = done(today, e.id());
                    extra.add(
                        new ExerciseView(
                            e.id(),
                            e.name(),
                            e.cues(),
                            e.pattern(),
                            Role.SECONDARY.name(),
                            e.load(),
                            e.perHand(),
                            e.perSide(),
                            done.size(),
                            0,
                            0,
                            90,
                            e.weighted() ? Progression.step(e, lb) : null,
                            null,
                            null,
                            null,
                            null,
                            Map.of(),
                            null,
                            done,
                            false,
                            settings.getOrDefault(e.id(), Map.of()),
                            List.of()
                        )
                    );
                });
            }
        }
        return extra;
    }

    private static ExerciseView view(
        Planned p,
        Target t,
        List<SetView> done,
        boolean planned,
        boolean lb,
        Map<String, Map<String, String>> settings,
        List<Progression.Warmup> warmups
    ) {
        Exercise e = p.exercise();
        return new ExerciseView(
            e.id(),
            e.name(),
            e.cues(),
            e.pattern(),
            p.role().name(),
            e.load(),
            e.perHand(),
            e.perSide(),
            p.sets(),
            p.low(),
            p.high(),
            p.restSeconds(),
            e.weighted() ? Progression.step(e, lb) : null,
            t.weightKg(),
            t.reps(),
            t.seconds(),
            t.reason(),
            t.params(),
            t.levelUp(),
            done,
            planned,
            settings.getOrDefault(e.id(), Map.of()),
            warmups
        );
    }

    private static Map<String, Object> brief(Exercise e, TrainingSetup setup) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", e.id());
        m.put("name", e.name());
        m.put("equipment", e.equipment());
        m.put("level", e.level());
        m.put("load", e.load());
        m.put("harder", e.level() > setup.level());
        return m;
    }

    private static Optional<WorkoutSet> best(List<WorkoutSet> sets) {
        return sets
            .stream()
            .filter(s -> s.getWeightKg() != null && s.getWeightKg() > 0 && s.getReps() != null && s.getReps() > 0)
            .max((a, b) -> Double.compare(Progression.e1rm(a.getWeightKg(), a.getReps()), Progression.e1rm(b.getWeightKg(), b.getReps())));
    }

    private Map<String, String> swaps(UserProfile profile) {
        if (profile.getExerciseSwaps() == null || profile.getExerciseSwaps().isBlank()) {
            return Map.of();
        }
        try {
            Map<String, String> raw = objectMapper.readValue(profile.getExerciseSwaps(), new TypeReference<Map<String, String>>() {});
            Map<String, String> valid = new LinkedHashMap<>();
            raw.forEach((k, v) -> {
                if (ExerciseLibrary.find(k).isPresent() && ExerciseLibrary.find(v).isPresent()) valid.put(k, v);
            });
            return valid;
        } catch (Exception e) {
            LOG.warn("Unreadable exercise swaps on profile {}: {}", profile.getId(), e.getMessage());
            return Map.of();
        }
    }

    private void saveSwaps(UserProfile profile, Map<String, String> swaps) {
        try {
            String json = objectMapper.writeValueAsString(swaps);
            if (json.length() > 2000) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Too many swaps.");
            }
            profile.setExerciseSwaps(json);
            userProfileRepository.save(profile);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Set<String> codes(String csv, Set<String> allowed) {
        if (csv == null || csv.isBlank()) {
            return Set.of();
        }
        return Arrays.stream(csv.split(",")).map(String::strip).filter(allowed::contains).collect(Collectors.toSet());
    }

    private static String join(List<String> values, Set<String> allowed, String field) {
        Set<String> out = new TreeSet<>();
        for (String v : values) {
            String code = v == null ? "" : v.strip().toLowerCase();
            if (!allowed.contains(code)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown " + field + ": " + v);
            }
            out.add(code);
        }
        return String.join(",", out);
    }

    private static int within(Integer value, int min, int max, String field) {
        if (value == null || value < min || value > max) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, field + " must be between " + min + " and " + max + ".");
        }
        return value;
    }

    private static int dayIndex(LocalDate date) {
        return date.getDayOfWeek().getValue() % 7;
    }

    /** The user's date, if within a week back and a day ahead of the server's; else 400. */
    private static LocalDate date(LocalDate clientDate) {
        LocalDate server = LocalDate.now(java.time.ZoneOffset.UTC);
        if (clientDate == null) {
            return server;
        }
        long days = java.time.temporal.ChronoUnit.DAYS.between(server, clientDate);
        if (days > 1 || days < -7) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Training can be logged for the last 7 days only.");
        }
        return clientDate;
    }

    private static double round1(double v) {
        return Math.round(v * 10) / 10.0;
    }

    private UserProfile profile(String login) {
        return userProfileRepository
            .findOneByUserLogin(login)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "Finish setting up your profile first."));
    }
}
