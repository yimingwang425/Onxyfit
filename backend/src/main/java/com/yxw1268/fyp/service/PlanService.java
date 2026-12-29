package com.yxw1268.fyp.service;

import com.yxw1268.fyp.domain.FoodLog;
import com.yxw1268.fyp.repository.FoodLogRepository;
import com.yxw1268.fyp.repository.WorkoutSetRepository;
import com.yxw1268.fyp.service.plan.BodySignals;
import com.yxw1268.fyp.service.training.Exercise;
import com.yxw1268.fyp.service.training.ExerciseLibrary;
import com.yxw1268.fyp.service.training.Progression;
import java.util.ArrayList;
import java.util.NavigableMap;
import java.util.TreeMap;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yxw1268.fyp.domain.Plan;
import com.yxw1268.fyp.domain.UserProfile;
import com.yxw1268.fyp.domain.enumeration.CookingEffort;
import com.yxw1268.fyp.domain.enumeration.MetabolicProfile;
import com.yxw1268.fyp.repository.PlanRepository;
import com.yxw1268.fyp.repository.ProgressLogRepository;
import com.yxw1268.fyp.repository.UserProfileRepository;
import com.yxw1268.fyp.security.SecurityUtils;
import com.yxw1268.fyp.service.dto.PlanDTO;
import com.yxw1268.fyp.service.mapper.PlanMapper;
import com.yxw1268.fyp.service.plan.Lang;
import com.yxw1268.fyp.service.plan.AdaptiveState;
import com.yxw1268.fyp.service.plan.DayTarget;
import com.yxw1268.fyp.service.plan.EnergyModel;
import com.yxw1268.fyp.service.plan.LogEntry;
import com.yxw1268.fyp.service.plan.PlanDetails;
import com.yxw1268.fyp.service.plan.PlanEngine;
import com.yxw1268.fyp.service.plan.PlanInput;
import com.yxw1268.fyp.service.plan.SafeGoal;
import com.yxw1268.fyp.service.plan.PlanTargets;
import com.yxw1268.fyp.service.plan.WeekConstraint;
import com.yxw1268.fyp.service.plan.WeeklyReport;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Service Implementation for managing {@link com.yxw1268.fyp.domain.Plan}.
 */
@Service
@Transactional
public class PlanService {

    private static final Logger LOG = LoggerFactory.getLogger(PlanService.class);

    /** How far back logs are read when adapting a plan. */
    /** Covers the energy model's window ({@link EnergyModel#WINDOW_DAYS}) and the progress chart. */
    static final int LOG_HISTORY_DAYS = 90;

    /** Someone who opened the app this recently gets meals generated ahead of time each week. */
    private static final Duration ACTIVE_WITHIN = Duration.ofDays(14);

    /** How often, at most, a look at the plan is written down. */
    private static final Duration VIEW_RECORD_INTERVAL = Duration.ofHours(1);

    private static final String MEALS_OK = "ok";
    private static final String MEALS_UNAVAILABLE = "llm_unavailable";
    /** The user has not agreed to AI processing; the numbers and the training plan need none. */
    private static final String MEALS_NEED_CONSENT = "consent";

    private final PlanRepository planRepository;
    private final ProgressLogRepository progressLogRepository;
    private final UserProfileRepository userProfileRepository;
    private final PlanMapper planMapper;
    private final MlServiceClient mlServiceClient;
    private final ObjectMapper objectMapper;

    private final WorkoutSetRepository workoutSetRepository;
    private final FoodLogRepository foodLogRepository;

    private final com.yxw1268.fyp.service.billing.BillingService billingService;

    public PlanService(
        PlanRepository planRepository,
        ProgressLogRepository progressLogRepository,
        UserProfileRepository userProfileRepository,
        PlanMapper planMapper,
        MlServiceClient mlServiceClient,
        WorkoutSetRepository workoutSetRepository,
        FoodLogRepository foodLogRepository,
        com.yxw1268.fyp.service.billing.BillingService billingService
    ) {
        this.billingService = billingService;
        this.workoutSetRepository = workoutSetRepository;
        this.foodLogRepository = foodLogRepository;
        this.planRepository = planRepository;
        this.progressLogRepository = progressLogRepository;
        this.userProfileRepository = userProfileRepository;
        this.planMapper = planMapper;
        this.mlServiceClient = mlServiceClient;

        this.objectMapper = new ObjectMapper();
    }

    /**
     * Save a plan.
     */
    public PlanDTO save(PlanDTO planDTO) {
        LOG.debug("Request to save Plan : {}", planDTO);
        Plan plan = planMapper.toEntity(planDTO);
        plan = planRepository.save(plan);
        return planMapper.toDto(plan);
    }

    /**
     * Update a plan.
     */
    public PlanDTO update(PlanDTO planDTO) {
        LOG.debug("Request to update Plan : {}", planDTO);
        Plan plan = planMapper.toEntity(planDTO);
        plan = planRepository.save(plan);
        return planMapper.toDto(plan);
    }

    /**
     * Partially update a plan.
     */
    public Optional<PlanDTO> partialUpdate(PlanDTO planDTO) {
        LOG.debug("Request to partially update Plan : {}", planDTO);

        return planRepository
            .findById(planDTO.getId())
            .map(existingPlan -> {
                planMapper.partialUpdate(existingPlan, planDTO);
                return existingPlan;
            })
            .map(planRepository::save)
            .map(planMapper::toDto);
    }

    /**
     * Get all the plans.
     */
    @Transactional(readOnly = true)
    public Page<PlanDTO> findAll(Pageable pageable) {
        LOG.debug("Request to get all Plans");
        return planRepository.findAll(pageable)
            .map(planMapper::toDto)
            .map(this::convertJsonToObject);
    }

    /**
     * Get the plans belonging to one user.
     */
    @Transactional(readOnly = true)
    public Page<PlanDTO> findAllForUser(String login, Pageable pageable) {
        LOG.debug("Request to get Plans of user {}", login);
        return planRepository.findAllByProfile_User_Login(login, pageable)
            .map(planMapper::toDto)
            .map(this::convertJsonToObject);
    }

    /**
     * Get one plan by id.
     */
    @Transactional(readOnly = true)
    public Optional<PlanDTO> findOne(Long id) {
        LOG.debug("Request to get Plan : {}", id);
        return planRepository.findById(id)
            .map(planMapper::toDto)
            .map(this::convertJsonToObject);
    }

    /**
     * Delete the plan by id.
     */
    public void delete(Long id) {
        LOG.debug("Request to delete Plan : {}", id);
        planRepository.deleteById(id);
    }

    /**
     * Generate a plan for the current user.
     */
    public PlanDTO generatePlanForCurrentUser() {
        String currentUserLogin = SecurityUtils.getCurrentUserLogin()
            .orElseThrow(() -> new RuntimeException("No user logged in"));
 
        LOG.info("Current user: {}", currentUserLogin);
 
        UserProfile profile = userProfileRepository.findOneByUserLogin(currentUserLogin)
            .orElseThrow(() -> new RuntimeException("User profile not found"));
 
        return generatePlanForProfile(profile);
    }

    /**
     * Get the plan the user is currently on, if one has been generated, noting that they looked at it.
     */
    public Optional<PlanDTO> findCurrentForUser(String login) {
        return planRepository
            .findFirstByProfile_User_LoginOrderByCreatedAtDesc(login)
            .map(plan -> {
                Instant now = Instant.now();
                if (plan.getLastViewedAt() == null || plan.getLastViewedAt().isBefore(now.minus(VIEW_RECORD_INTERVAL))) {
                    plan.setLastViewedAt(now);
                    plan = planRepository.save(plan);
                }
                return plan;
            })
            .map(planMapper::toDto)
            .map(this::convertJsonToObject);
    }

    /**
     * Generate this week's plan for a profile at the user's request, with meals.
     */
    public PlanDTO generatePlanForProfile(UserProfile profile) {
        return generatePlanForProfile(profile, true);
    }

    /**
     * Generate this week's plan as part of the weekly run. Everyone gets new targets and training;
     * meals, which cost an LLM call, are only generated for people who have opened the app recently.
     * Anyone else gets theirs the next time they do.
     */
    public PlanDTO regenerateWeekly(UserProfile profile) {
        Instant activeSince = Instant.now().minus(ACTIVE_WITHIN);
        boolean active = planRepository
            .findFirstByProfileIdOrderByCreatedAtDesc(profile.getId())
            .map(Plan::getLastViewedAt)
            .filter(viewed -> viewed.isAfter(activeSince))
            .isPresent();
        return generatePlanForProfile(profile, active);
    }

    /**
     * Generate this week's plan for a profile, replacing the previous one.
     *
     * The targets come from {@link PlanEngine}; what the user logged while on the previous plan
     * adjusts them. Meals are then requested for those targets. If no meals can be produced the
     * plan is still saved, without them, so targets and training are never lost to an LLM outage.
     */
    private PlanDTO generatePlanForProfile(UserProfile profile, boolean withMeals) {
        LOG.info("Generating plan for user profile: id={}, goal={}, meals={}", profile.getId(), profile.getGoal(), withMeals);

        Instant now = Instant.now();
        Optional<Plan> previous = planRepository.findFirstByProfileIdOrderByCreatedAtDesc(profile.getId());
        PlanDetails previousDetails = previous.map(this::readDetails).orElse(null);

        // Plans made before the engine existed carry no details, and start from scratch.
        AdaptiveState state = AdaptiveState.INITIAL;
        BodySignals signals = BodySignals.NONE;
        List<LogEntry> logs = List.of();
        if (previousDetails != null) {
            logs = recentLogs(profile, now, previousDetails);
            Plan prev = previous.orElseThrow();
            state = PlanEngine.adapt(previousDetails, prev.getCreatedAt(), logs, now, Lang.of(profile.getLocale()));
            if (PlanEngine.hasRunItsWeek(prev.getCreatedAt(), now)) {
                signals = bodySignals(profile, LocalDate.ofInstant(now, ZoneOffset.UTC));
                state = PlanEngine.crossCheck(
                    state,
                    SafeGoal.of(profile).goal(),
                    PlanEngine.weeklyTissueChange(
                        previousDetails,
                        LocalDate.ofInstant(prev.getCreatedAt(), ZoneOffset.UTC),
                        logs,
                        LocalDate.ofInstant(now, ZoneOffset.UTC)
                    ),
                    profile.getWeightKg() == null ? 0 : profile.getWeightKg().doubleValue(),
                    signals,
                    previousDetails.calorieAdjustmentKcal(),
                    Lang.of(profile.getLocale())
                );
            }
        }
        if (previousDetails != null) {
            state = PlanEngine.rebased(state, previousDetails, toInput(profile));
        }
        // Something the user asked for "this week only" lasts until the plan has run its week
        WeekConstraint constraint = previousDetails != null && !PlanEngine.hasRunItsWeek(previous.orElseThrow().getCreatedAt(), now)
            ? previousDetails.weekConstraint()
            : null;
        PlanTargets targets = PlanEngine.build(toInput(profile), state, constraint);

        Plan plan = new Plan();
        plan.setProfile(profile);
        plan.setCaloriesKcal(targets.caloriesKcal());
        plan.setProteinG(BigDecimal.valueOf(targets.proteinG()));
        plan.setCarbsG(BigDecimal.valueOf(targets.carbsG()));
        plan.setFatG(BigDecimal.valueOf(targets.fatG()));
        plan.setWorkoutType(targets.workoutType());
        plan.setWorkoutIntensity(BigDecimal.valueOf(targets.workoutIntensity()));
        plan.setSource("ADAPTIVE_ENGINE");
        plan.setCreatedAt(now);
        plan.setLastViewedAt(previous.map(Plan::getLastViewedAt).orElse(null));
        try {
            // the new plan carries what the old ones asked for, so the energy model can read past days
            PlanDetails stored = previousDetails == null
                ? targets.details()
                : targets
                      .details()
                      .withHistory(previousDetails.historyAfter(LocalDate.ofInstant(previous.orElseThrow().getCreatedAt(), ZoneOffset.UTC)))
                      // a plan remade mid-week still stands for what the last full week changed
                      .withChanges(PlanEngine.hasRunItsWeek(previous.orElseThrow().getCreatedAt(), now) ? state.reasons() : previousDetails.changes());
            plan.setDetailsJson(objectMapper.writeValueAsString(stored));
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize plan details", e);
        }

        // A report is written when a plan has run its week; regenerating mid-week keeps the one in place.
        if (previousDetails != null && PlanEngine.hasRunItsWeek(previous.orElseThrow().getCreatedAt(), now)) {
            plan.setWeeklyReport(
                WeeklyReport.compose(
                    PlanEngine.summarize(previousDetails, logs, now),
                    state.reasons(),
                    targets,
                    Lang.of(profile.getLocale()),
                    SafeGoal.of(profile).goal(),
                    signals,
                    profile.getWeightKg() == null ? 0 : profile.getWeightKg().doubleValue()
                )
            );
        } else {
            plan.setWeeklyReport(previous.map(Plan::getWeeklyReport).orElse(null));
        }

        String mealStatus = null;
        if (withMeals) {
            mealStatus = attachMeals(plan, profile, targets.details().days());
        }

        progressLogRepository.detachPlansOfProfile(profile.getId());
        planRepository.deleteAllByProfileId(profile.getId());
        plan = planRepository.save(plan);

        LOG.info(
            "Plan saved: id={}, calories={}, workout={}, calorieAdjustment={}, trainingOffset={}, meals={}",
            plan.getId(),
            plan.getCaloriesKcal(),
            plan.getWorkoutType(),
            targets.details().calorieAdjustmentKcal(),
            targets.details().trainingOffset(),
            plan.getMealPlanJson() != null
        );

        PlanDTO dto = convertJsonToObject(planMapper.toDto(plan));
        dto.setMealStatus(mealStatus);
        return dto;
    }

    /**
     * Generate meals for the current user's existing plan, leaving its targets and training as
     * they are. Used when a plan has no meals yet, or its meals could not be generated earlier.
     */
    public PlanDTO regenerateMealsForCurrentUser() {
        String login = SecurityUtils.getCurrentUserLogin().orElseThrow(() -> new RuntimeException("No user logged in"));
        UserProfile profile = userProfileRepository
            .findOneByUserLogin(login)
            .orElseThrow(() -> new RuntimeException("User profile not found"));
        return regenerateMeals(profile);
    }

    /**
     * Generate meals for a profile's existing plan, leaving its targets and training as they are.
     */
    public PlanDTO regenerateMeals(UserProfile profile) {
        Optional<Plan> current = planRepository.findFirstByProfileIdOrderByCreatedAtDesc(profile.getId());
        PlanDetails details = current.map(this::readDetails).orElse(null);
        if (details == null) {
            // No plan yet, or one from before the engine: build a full one
            return generatePlanForProfile(profile, true);
        }

        Plan plan = current.orElseThrow();
        String mealStatus = attachMeals(plan, profile, details.days());
        PlanDTO dto = convertJsonToObject(planMapper.toDto(planRepository.save(plan)));
        dto.setMealStatus(mealStatus);
        return dto;
    }

    /**
     * The plan a profile is on, without noting that the user looked at it.
     */
    @Transactional(readOnly = true)
    public Optional<PlanDTO> currentPlan(UserProfile profile) {
        return planRepository.findFirstByProfileIdOrderByCreatedAtDesc(profile.getId()).map(planMapper::toDto).map(this::convertJsonToObject);
    }

    /**
     * The details of the plan a profile is on, if it has one built by the engine.
     */
    @Transactional(readOnly = true)
    public Optional<PlanDetails> currentDetails(UserProfile profile) {
        return planRepository.findFirstByProfileIdOrderByCreatedAtDesc(profile.getId()).map(this::readDetails);
    }

    /**
     * What the current plan would become under a week-only constraint, without changing anything.
     */
    @Transactional(readOnly = true)
    public Optional<PlanTargets> previewWeekConstraint(UserProfile profile, WeekConstraint constraint) {
        return currentDetails(profile).map(details -> PlanEngine.build(toInput(profile), stateOf(details), constraint));
    }

    /**
     * Rework the current plan's targets and training for a week-only constraint (null lifts it).
     * The plan keeps its place in the weekly cycle, and its meals.
     */
    public Optional<PlanDTO> applyWeekConstraint(UserProfile profile, WeekConstraint constraint) {
        Optional<Plan> current = planRepository.findFirstByProfileIdOrderByCreatedAtDesc(profile.getId());
        PlanDetails details = current.map(this::readDetails).orElse(null);
        if (details == null) {
            return Optional.empty();
        }

        Plan plan = current.orElseThrow();
        return Optional.of(rebuildInPlace(plan, PlanEngine.build(toInput(profile), stateOf(details), constraint)));
    }

    /** Marks, in the weekly report, that the user turned down the lighter week it announces. */
    static String keptUsualVolume(Lang lang) {
        return lang.pick("You chose to keep your usual training volume this week.", "你选择本周保持平常的训练量。");
    }

    /**
     * Undo the lighter week the plan was given because the user reported being run down: they
     * would rather train as usual. Everything else about the plan stays, including anything they
     * asked for this week. It lasts until the next weekly plan, which looks at the new week afresh.
     */
    public Optional<PlanDTO> keepUsualTrainingVolume(UserProfile profile) {
        Optional<Plan> current = planRepository.findFirstByProfileIdOrderByCreatedAtDesc(profile.getId());
        PlanDetails details = current.map(this::readDetails).orElse(null);
        if (details == null) {
            return Optional.empty();
        }
        Plan plan = current.orElseThrow();
        if (!details.recoveryWeek()) {
            return Optional.of(convertJsonToObject(planMapper.toDto(plan)));
        }

        AdaptiveState state = new AdaptiveState(details.calorieAdjustmentKcal(), details.trainingOffset(), false, List.of(), details.learned());
        String kept = keptUsualVolume(Lang.of(profile.getLocale()));
        if (plan.getWeeklyReport() != null && !plan.getWeeklyReport().contains(kept)) {
            plan.setWeeklyReport(plan.getWeeklyReport() + (kept.endsWith("。") ? "" : " ") + kept);
        }
        return Optional.of(rebuildInPlace(plan, PlanEngine.build(toInput(profile), PlanEngine.rebased(state, details, toInput(profile)), details.weekConstraint())));
    }

    /**
     * Rework the current plan's training after the user changed their training days: same week,
     * same adaptive state, same week-only constraint, same meals.
     */
    public Optional<PlanDTO> refreshTraining(UserProfile profile) {
        Optional<Plan> current = planRepository.findFirstByProfileIdOrderByCreatedAtDesc(profile.getId());
        PlanDetails details = current.map(this::readDetails).orElse(null);
        if (details == null) {
            return Optional.empty();
        }
        return Optional.of(rebuildInPlace(current.orElseThrow(), PlanEngine.build(toInput(profile), PlanEngine.rebased(stateOf(details), details, toInput(profile)), details.weekConstraint())));
    }

    /** Give an existing plan new targets and training; it keeps its id, its place in the weekly cycle and its meals. */
    private PlanDTO rebuildInPlace(Plan plan, PlanTargets targets) {
        plan.setCaloriesKcal(targets.caloriesKcal());
        plan.setProteinG(BigDecimal.valueOf(targets.proteinG()));
        plan.setCarbsG(BigDecimal.valueOf(targets.carbsG()));
        plan.setFatG(BigDecimal.valueOf(targets.fatG()));
        plan.setWorkoutType(targets.workoutType());
        plan.setWorkoutIntensity(BigDecimal.valueOf(targets.workoutIntensity()));
        PlanDetails before = readDetails(plan);
        try {
            plan.setDetailsJson(objectMapper.writeValueAsString(
                    targets
                        .details()
                        .withHistory(before == null ? null : before.targetHistory())
                        .withChanges(before == null ? null : before.changes())
                ));
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize plan details", e);
        }
        return convertJsonToObject(planMapper.toDto(planRepository.save(plan)));
    }

    private static AdaptiveState stateOf(PlanDetails details) {
        return new AdaptiveState(details.calorieAdjustmentKcal(), details.trainingOffset(), details.recoveryWeek(), List.of(), details.learned());
    }

    /**
     * One meal of the current plan (day 0 = Sunday; slot "breakfast", "lunch", "dinner" or "snack"), if it is there.
     */
    @Transactional(readOnly = true)
    public Optional<Map<String, Object>> currentMeal(UserProfile profile, int day, String slot) {
        return planRepository
            .findFirstByProfileIdOrderByCreatedAtDesc(profile.getId())
            .map(this::readMeals)
            .map(week -> week.get(String.valueOf(day)))
            .map(meals -> meals.get(slot));
    }

    /**
     * The meals of one day of the current plan, keyed by slot.
     */
    @Transactional(readOnly = true)
    public Map<String, Map<String, Object>> currentMealsOfDay(UserProfile profile, int day) {
        return planRepository
            .findFirstByProfileIdOrderByCreatedAtDesc(profile.getId())
            .map(this::readMeals)
            .map(week -> week.get(String.valueOf(day)))
            .orElse(Map.of());
    }

    /**
     * Put a different meal into one slot of the current plan.
     */
    public Optional<PlanDTO> replaceMeal(UserProfile profile, int day, String slot, Map<String, Object> meal) {
        Optional<Plan> current = planRepository.findFirstByProfileIdOrderByCreatedAtDesc(profile.getId());
        if (current.isEmpty()) {
            return Optional.empty();
        }
        Plan plan = current.orElseThrow();
        Map<String, Map<String, Map<String, Object>>> week = readMeals(plan);
        Map<String, Map<String, Object>> meals = week.get(String.valueOf(day));
        if (meals == null || !meals.containsKey(slot)) {
            return Optional.empty();
        }
        meals.put(slot, meal);
        try {
            plan.setMealPlanJson(objectMapper.writeValueAsString(week));
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize meal plan", e);
        }
        return Optional.of(convertJsonToObject(planMapper.toDto(planRepository.save(plan))));
    }

    /** day ("0".."6") -> slot -> meal; empty if the plan has no usable meals. */
    private Map<String, Map<String, Map<String, Object>>> readMeals(Plan plan) {
        if (plan.getMealPlanJson() == null) {
            return new HashMap<>();
        }
        try {
            return objectMapper.readValue(plan.getMealPlanJson(), new TypeReference<Map<String, Map<String, Map<String, Object>>>>() {});
        } catch (Exception e) {
            LOG.warn("Unreadable meals on plan {}: {}", plan.getId(), e.getMessage());
            return new HashMap<>();
        }
    }

    private static PlanInput toInput(UserProfile profile) {
        return new PlanInput(
            profile.getAge(),
            profile.getHeightCm().doubleValue(),
            profile.getWeightKg().doubleValue(),
            profile.getMetabolicProfile() == MetabolicProfile.PROFILE_1,
            profile.getActivityLevel(),
            SafeGoal.of(profile).goal(),
            profile.getDietPref(),
            profile.getTrainingDays(),
            Lang.of(profile.getLocale()),
            SafeGoal.note(profile)
        );
    }

    private PlanDetails readDetails(Plan plan) {
        if (plan.getDetailsJson() == null) {
            return null;
        }
        try {
            return objectMapper.readValue(plan.getDetailsJson(), PlanDetails.class);
        } catch (Exception e) {
            LOG.warn("Unreadable details on plan {}: {}", plan.getId(), e.getMessage());
            return null;
        }
    }

    /**
     * What the training and food logs of the last weeks say: the direction of each compound lift's
     * estimated max, and the protein eaten on days with enough food logged.
     */
    BodySignals bodySignals(UserProfile profile, LocalDate today) {
        Map<String, NavigableMap<LocalDate, Double>> lifts = new HashMap<>();
        workoutSetRepository
            .findByProfileIdAndLogDateBetweenOrderByLogDateAscIdAsc(profile.getId(), today.minusDays(BodySignals.STRENGTH_WINDOW_DAYS - 1L), today)
            .forEach(s -> {
                Exercise e = ExerciseLibrary.find(s.getExerciseId()).orElse(null);
                if (e == null || !e.compound() || !e.weighted() || s.getWeightKg() == null || s.getWeightKg() <= 0 || s.getReps() == null || s.getReps() <= 0) {
                    return;
                }
                lifts.computeIfAbsent(e.id(), k -> new TreeMap<>()).merge(s.getLogDate(), Progression.e1rm(s.getWeightKg(), s.getReps()), Math::max);
            });
        Map<LocalDate, List<FoodLog>> food = new TreeMap<>();
        foodLogRepository
            .findByProfileIdAndLogDateBetweenOrderByLogDateAsc(profile.getId(), today.minusDays(7), today.minusDays(1))
            .forEach(f -> food.computeIfAbsent(f.getLogDate(), d -> new ArrayList<>()).add(f));
        Map<LocalDate, Double> protein = new TreeMap<>();
        food.forEach((d, entries) -> {
            if (entries.size() >= 2) {
                protein.put(d, entries.stream().mapToDouble(f -> f.getProteinG() == null ? 0 : f.getProteinG()).sum());
            }
        });
        NavigableMap<LocalDate, Double> waist = new TreeMap<>();
        progressLogRepository
            .findAllByProfileIdAndLogDateGreaterThanEqualOrderByLogDateAsc(profile.getId(), today.minusDays(BodySignals.WAIST_WINDOW_DAYS))
            .forEach(l -> {
                if (l.getWaistCm() != null) {
                    waist.put(l.getLogDate(), l.getWaistCm().doubleValue());
                }
            });
        return BodySignals.of(lifts, protein, profile.getWeightKg() == null ? 0 : profile.getWeightKg().doubleValue()).withWaist(
            BodySignals.waistChange(waist, today)
        );
    }

    /** Days shown on the progress chart. */
    static final int TREND_CHART_DAYS = 90;
    /** Days the "how much did you eat against target" comparison looks back over. */
    static final int INTAKE_COMPARE_DAYS = 14;
    /** Food-logged days needed before the maintenance shown is read from what was eaten rather than planned. */
    static final int FOOD_LOG_DAYS_FOR_EXPENDITURE = 10;

    /**
     * Body weight as a trend, maintenance as measured, and the waist.
     *
     * @param points every day from the first weigh-in shown: the scale reading if any, and the trend
     * @param trendKg the estimated true weight today, null without weigh-ins
     * @param weeklyChangeKg how the trend moved per week over the last two weeks
     * @param trendReady enough weigh-ins, far enough apart, to read a direction
     * @param expenditureKcal the estimated real maintenance, null until certain enough to show
     * @param expenditureSdKcal its uncertainty, one SD
     * @param expenditureFromFood the estimate reads what was eaten from the food log; otherwise
     *     from the plan's targets, which makes it "maintenance as you follow the plan"
     * @param formulaKcal maintenance from the population formula, for comparison
     * @param weighInsNeeded weigh-ins still missing before a trend can be read
     * @param loggedDays food-logged days in the last two weeks that count
     * @param loggedAvgKcal what those days averaged
     * @param targetAvgKcal what the plan asked for on those days
     * @param waist waist measurements, oldest first
     * @param waistChangeCm the waist over four weeks, null without two measurements two weeks apart
     * @param insightLocked the measured maintenance is a Pro feature and this account is on the free plan:
     *     it is left out (the weight trend and the intake comparison stay)
     * @param learning what was known at the start of each plan so far, oldest first; empty when locked
     * @param foodLogWouldTell weight moves slower than planned and only a few days of food logs can say
     *     whether that is what was eaten or what is burned
     */
    public record BodyTrend(
        List<EnergyModel.Point> points,
        Double trendKg,
        Double weeklyChangeKg,
        boolean trendReady,
        Integer expenditureKcal,
        Integer expenditureSdKcal,
        boolean expenditureFromFood,
        Integer formulaKcal,
        int weighInsNeeded,
        int loggedDays,
        Integer loggedAvgKcal,
        Integer targetAvgKcal,
        List<WaistPoint> waist,
        Double waistChangeCm,
        boolean insightLocked,
        List<LearningPoint> learning,
        boolean foodLogWouldTell
    ) {}

    /**
     * What was known when one plan started.
     *
     * @param maintenanceKcal what the user was thought to burn, read against the plans' targets
     * @param sdKcal how unsure that was, one SD
     * @param targetKcal the calories the plan asked for, a day on average
     */
    public record LearningPoint(LocalDate from, int maintenanceKcal, int sdKcal, int targetKcal) {}

    public record WaistPoint(LocalDate date, double cm) {}

    @Transactional(readOnly = true)
    public BodyTrend bodyTrend(UserProfile profile, LocalDate today) {
        Instant now = today.atTime(12, 0).toInstant(ZoneOffset.UTC);
        Optional<Plan> current = planRepository.findFirstByProfileIdOrderByCreatedAtDesc(profile.getId());
        PlanDetails details = current.map(this::readDetails).orElse(null);
        LocalDate started = current.map(p -> LocalDate.ofInstant(p.getCreatedAt(), ZoneOffset.UTC)).orElse(null);
        double formula = details != null
            ? details.formulaMaintenanceKcal()
            : PlanEngine.build(toInput(profile), AdaptiveState.INITIAL).details().formulaMaintenanceKcal();
        java.util.function.Function<LocalDate, Double> planned = EnergyModel.plannedFrom(details, started);
        // what plans learned was read against their targets; this estimate reads the food log too
        EnergyModel.Past past = EnergyModel.pastOf(details, started);

        List<LogEntry> logs = recentLogs(profile, now, details);
        List<EnergyModel.Day> days = logs.stream().map(l -> new EnergyModel.Day(l.date(), l.weightKg(), l.loggedKcal())).toList();
        EnergyModel.Estimate chart = EnergyModel.estimate(days, past.formulaOnly(), formula, today, TREND_CHART_DAYS);
        LocalDate windowStart = today.minusDays(EnergyModel.WINDOW_DAYS - 1L);
        boolean fromFood = days.stream().filter(d -> d.loggedKcal() != null && !d.date().isBefore(windowStart)).count() >= FOOD_LOG_DAYS_FOR_EXPENDITURE;
        EnergyModel.Estimate recent = EnergyModel.estimate(days, fromFood ? past.formulaOnly() : past, formula, today, EnergyModel.WINDOW_DAYS);

        List<LogEntry> lastTwoWeeks = logs.stream().filter(l -> l.loggedKcal() != null && l.date().isAfter(today.minusDays(INTAKE_COMPARE_DAYS + 1L))).toList();
        Integer loggedAvg = lastTwoWeeks.isEmpty()
            ? null
            : (int) Math.round(lastTwoWeeks.stream().mapToDouble(LogEntry::loggedKcal).average().orElse(0));
        Integer targetAvg = lastTwoWeeks.isEmpty() || details == null
            ? null
            : (int) Math.round(lastTwoWeeks.stream().mapToDouble(l -> planned.apply(l.date())).average().orElse(0));

        boolean locked = profile.getUser() != null && !billingService.isPro(profile.getUser().getLogin());
        boolean showExpenditure = !locked && recent != null && recent.maintenanceReady() && (fromFood || details != null);
        int weighIns = recent == null ? 0 : recent.weighIns();

        NavigableMap<LocalDate, Double> waistByDay = new TreeMap<>();
        progressLogRepository
            .findAllByProfileIdAndLogDateGreaterThanEqualOrderByLogDateAsc(profile.getId(), today.minusDays(TREND_CHART_DAYS))
            .forEach(l -> {
                if (l.getWaistCm() != null) {
                    waistByDay.put(l.getLogDate(), l.getWaistCm().doubleValue());
                }
            });

        return new BodyTrend(
            chart == null ? List.of() : chart.points(),
            recent == null ? null : recent.trendKg(),
            recent == null ? null : recent.weeklyChangeKg(),
            recent != null && recent.trendReady(),
            showExpenditure ? (int) Math.round(recent.maintenanceKcal() / 10) * 10 : null,
            showExpenditure ? (int) Math.round(recent.maintenanceSdKcal() / 10) * 10 : null,
            fromFood,
            (int) Math.round(formula),
            Math.max(0, PlanEngine.MIN_WEIGH_INS - weighIns),
            lastTwoWeeks.size(),
            loggedAvg,
            targetAvg,
            waistByDay.entrySet().stream().map(e -> new WaistPoint(e.getKey(), e.getValue())).toList(),
            BodySignals.waistChange(waistByDay, today),
            locked,
            locked ? List.of() : learning(details, started),
            !locked && details != null && PlanEngine.foodLogWouldTell(details, logs, today)
        );
    }

    /** How the estimate of what the user burns came closer, plan by plan. */
    private static List<LearningPoint> learning(PlanDetails details, LocalDate started) {
        List<LearningPoint> out = new ArrayList<>();
        if (details == null) {
            return out;
        }
        for (PlanDetails.PastWeek w : details.historyAfter(started)) {
            if (w.formulaKcal() != null) {
                boolean known = w.learned() != null;
                out.add(
                    new LearningPoint(
                        w.fromDate(),
                        known ? w.learned().maintenanceKcal() : w.formulaKcal(),
                        known ? w.learned().sdKcal() : EnergyModel.formulaSd(w.formulaKcal()),
                        (int) Math.round(w.calories().stream().mapToInt(Integer::intValue).average().orElse(0) / 10) * 10
                    )
                );
            }
        }
        return out;
    }

    /**
     * Check-ins, with the calories of each past day that was food-logged well enough to count:
     * at least two entries adding up to most of the day's target. Today is left out: it isn't over.
     *
     * @param plan the plan whose targets judge "most of the day", or null
     */
    List<LogEntry> recentLogs(UserProfile profile, Instant now, PlanDetails plan) {
        LocalDate today = LocalDate.ofInstant(now, ZoneOffset.UTC);
        LocalDate from = today.minusDays(LOG_HISTORY_DAYS);
        java.util.function.Function<LocalDate, Double> planned = EnergyModel.plannedFrom(plan, null);
        Map<LocalDate, List<FoodLog>> food = new TreeMap<>();
        foodLogRepository
            .findByProfileIdAndLogDateBetweenOrderByLogDateAsc(profile.getId(), from, today.minusDays(1))
            .forEach(f -> food.computeIfAbsent(f.getLogDate(), d -> new ArrayList<>()).add(f));
        Map<LocalDate, Double> logged = new TreeMap<>();
        food.forEach((date, entries) -> {
            double kcal = entries.stream().mapToDouble(f -> f.getKcal() == null ? 0 : f.getKcal()).sum();
            Double target = planned.apply(date);
            double enough = target == null ? MIN_LOGGED_KCAL : LOGGED_SHARE_OF_TARGET * target;
            if (entries.size() >= 2 && kcal >= enough) {
                logged.put(date, kcal);
            }
        });

        List<LogEntry> logs = new ArrayList<>();
        progressLogRepository
            .findAllByProfileIdAndLogDateGreaterThanEqualOrderByLogDateAsc(profile.getId(), from)
            .forEach(log ->
                logs.add(
                    new LogEntry(
                        log.getLogDate(),
                        log.getWeightKg() == null ? null : log.getWeightKg().doubleValue(),
                        Boolean.TRUE.equals(log.getCompletedWorkout()),
                        // feeling tired after training is normal, so only a mood from before it counts
                        Boolean.TRUE.equals(log.getMoodAfterWorkout()) ? null : log.getMood(),
                        logged.remove(log.getLogDate())
                    )
                )
            );
        // food-logged days without a check-in
        logged.forEach((date, kcal) -> logs.add(new LogEntry(date, null, false, null, kcal)));
        logs.sort(java.util.Comparator.comparing(LogEntry::date));
        return logs;
    }

    /** A food-logged day counts toward intake when it reaches this share of its target. */
    static final double LOGGED_SHARE_OF_TARGET = 0.6;
    /** ... or, with no target to compare with, this many kcal. */
    static final double MIN_LOGGED_KCAL = 1000;

    /**
     * Ask the ML service for a week of meals matching the day targets and put them on the plan.
     * Meals already on the plan are kept if no new ones could be made.
     *
     * @return "ok", or the reason there are no new meals
     */
    @SuppressWarnings("unchecked")
    private String attachMeals(Plan plan, UserProfile profile, List<DayTarget> days) {
        Optional<AiConsent> consent = AiConsent.of(profile);
        if (consent.isEmpty()) {
            return MEALS_NEED_CONSENT;
        }
        DayTarget rest = days.stream().filter(day -> !day.training()).findFirst().orElse(days.get(0));
        DayTarget training = days.stream().filter(DayTarget::training).findFirst().orElse(rest);

        Map<String, Object> request = new HashMap<>();
        request.put(
            "restDay",
            Map.of("calories", rest.calories(), "proteinG", rest.proteinG(), "carbsG", rest.carbsG(), "fatG", rest.fatG())
        );
        request.put("trainingFuelKcal", Math.max(0, training.calories() - rest.calories()));
        request.put("trainingDays", days.stream().map(DayTarget::training).toList());
        request.put("dietPref", profile.getDietPref().name());
        request.put("cookingEffort", (profile.getCookingEffort() == null ? CookingEffort.SIMPLE : profile.getCookingEffort()).name());
        request.put("allergies", DietaryRestrictions.parseAllergies(profile.getAllergies()).stream().map(Enum::name).toList());
        request.put("dislikes", DietaryRestrictions.parseDislikes(profile.getFoodDislikes()));
        // a Chinese user also gets each meal's name and steps in Chinese
        request.put("locale", Lang.of(profile.getLocale()) == Lang.ZH ? "zh" : "en");

        try {
            Map<String, Object> response = mlServiceClient.mealPlan(consent.orElseThrow(), request);
            Object meals = response.get("weeklyMealPlan");
            if (meals instanceof Map<?, ?> week && !week.isEmpty()) {
                plan.setMealPlanJson(objectMapper.writeValueAsString(meals));
                return MEALS_OK;
            }
            String status = response.get("status") instanceof String reason && !MEALS_OK.equals(reason) ? reason : MEALS_UNAVAILABLE;
            LOG.warn("No meal plan for profile {}: {}", profile.getId(), status);
            return status;
        } catch (Exception e) {
            LOG.error("Meal plan generation failed for profile {}: {}", profile.getId(), e.getMessage());
            return MEALS_UNAVAILABLE;
        }
    }

    /**
     * Convert stored JSON string back to object for frontend consumption.
     */
    private PlanDTO convertJsonToObject(PlanDTO dto) {
        if (dto != null && dto.getDetailsJson() != null) {
            try {
                dto.setDetails(objectMapper.readValue(dto.getDetailsJson(), Object.class));
            } catch (Exception e) {
                LOG.warn("Failed to parse stored plan details JSON: {}", e.getMessage());
            }
        }
        if (dto != null && dto.getMealPlanJson() != null) {
            try {
                Object mealObject = objectMapper.readValue(dto.getMealPlanJson(), Object.class);
                dto.setMealPlan(mealObject);
            } catch (Exception e) {
                LOG.warn("Failed to parse stored meal plan JSON: {}", e.getMessage());
            }
        }
        return dto;
    }
}