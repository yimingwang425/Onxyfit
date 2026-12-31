package com.yxw1268.fyp.service.plan;

import com.yxw1268.fyp.domain.enumeration.DietPref;
import com.yxw1268.fyp.domain.enumeration.Goal;
import com.yxw1268.fyp.domain.enumeration.WorkoutType;
import com.yxw1268.fyp.service.training.ProgramBuilder;
import com.yxw1268.fyp.service.training.TrainingSetup;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Function;
import java.util.Locale;

/**
 * Computes a week of coupled nutrition and training targets, and learns from a user's logs.
 *
 * <p>Coupling runs both ways. Training drives nutrition: days with a session get the energy that
 * session costs, as carbohydrate, and protein rises with weekly training frequency. Nutrition
 * drives training: in a calorie deficit sets are cut because recovery is limited, in a surplus
 * they are added.
 *
 * <p>Adaptation closes the loop each week: the weight trend corrects the estimate of the user's
 * maintenance calories, and the share of sessions actually completed moves the training load.
 *
 * <p>Everything here is a pure function of its arguments.
 */
public final class PlanEngine {

    static final double KCAL_PER_KG = 7700;

    static final int MAX_WEEKLY_CALORIE_STEP = 150;
    static final int MAX_CALORIE_ADJUSTMENT = 500;
    /** Or this share of the formula, where that is more: a quarter covers all but the rarest people. */
    static final double MAX_ADJUSTMENT_SHARE = 0.25;
    /** Corrections smaller than this are measurement noise. */
    static final int MIN_CALORIE_STEP = 25;
    /** The energy model's estimate moves targets only when it is this many SDs from where they are. */
    static final double UNCERTAINTY_DEADBAND = 0.3;

    // The weight trend is read from the weigh-ins of the last TREND_WINDOW_DAYS only, and only when
    // there are at least MIN_WEIGH_INS of them with the first and last at least MIN_TREND_SPAN_DAYS
    // apart. Day-to-day weight swings by around half a kilo, so anything less can't tell a trend
    // of a few hundred grams a week from noise.
    static final int TREND_WINDOW_DAYS = 28;
    public static final int MIN_WEIGH_INS = 6;
    static final int MIN_TREND_SPAN_DAYS = 14;
    /** A plan must have been followed about a week before its results say anything. */
    static final Duration MIN_PLAN_AGE = Duration.ofDays(6);

    static final int MIN_TRAINING_OFFSET = -3;

    /** This many tired or stressed days in a week make the next week a lighter one. */
    static final int RUN_DOWN_DAYS_FOR_RECOVERY = 3;

    private static final String REST = "Rest";

    // Index 0 = Sunday. For users who haven't chosen their training days; chosen days use ProgramBuilder's schedules.
    private static final String[][] SCHEDULES = {
        { REST, "FullBody", REST, "FullBody", REST, "FullBody", REST },
        { REST, "Upper", "Lower", "Upper", "Lower", REST, REST },
        { REST, "Push", "Pull", "Legs", "Push", "Pull", REST },
    };
    private static final WorkoutType[] WORKOUT_TYPES = { WorkoutType.FBW, WorkoutType.UPPER_LOWER, WorkoutType.PPL };

    private PlanEngine() {}

    // ------------------------------------------------------------------ building a plan

    public static PlanTargets build(PlanInput input, AdaptiveState state) {
        return build(input, state, null);
    }

    /**
     * @param constraint what the user asked for this week only, or null
     */
    public static PlanTargets build(PlanInput input, AdaptiveState state, WeekConstraint constraint) {
        List<String> reasons = new ArrayList<>(state.reasons());
        Lang lang = input.lang();
        if (input.goalNote() != null) {
            reasons.add(input.goalNote());
        }

        // --- energy
        double bmr = bmr(input);
        int formulaMaintenance = (int) Math.round(bmr * activityFactor(input));
        int most = Math.max(MAX_CALORIE_ADJUSTMENT, (int) (MAX_ADJUSTMENT_SHARE * formulaMaintenance));
        int adjustment = clamp(state.calorieAdjustmentKcal(), -most, most);
        int maintenance = formulaMaintenance + adjustment;

        double target =
            switch (input.goal()) {
                case LOSE -> maintenance - Math.min(0.20 * maintenance, 500);
                case GAIN -> maintenance + Math.min(0.10 * maintenance, 300);
                default -> maintenance;
            };
        double floor = Math.max(bmr, input.male() ? 1500 : 1200);
        if (target < floor) {
            target = floor;
            reasons.add(lang.pick("Your calorie target is held at a safe minimum rather than cut further.", "热量目标停在安全下限，不再继续往下减。"));
        }

        // --- training programme
        int baseLevel =
            switch (input.activityLevel()) {
                case SEDENTARY, LIGHT -> 0;
                case MODERATE -> 1;
                default -> 2;
            };
        if (input.age() >= 65) {
            baseLevel = 0;
        } else if (input.age() >= 55) {
            baseLevel = Math.min(baseLevel, 1);
        }
        int offset = clamp(state.trainingOffset(), MIN_TRAINING_OFFSET, 0);
        int level = Math.max(0, baseLevel + offset);
        String[] base = SCHEDULES[level];
        WorkoutType workoutType = WORKOUT_TYPES[level];
        boolean belowLightest = baseLevel + offset < 0;
        if (input.trainingDays() != null) {
            // the days the user chose; missed sessions take days off, down to two
            int chosen = clamp(input.trainingDays(), TrainingSetup.MIN_DAYS, TrainingSetup.MAX_DAYS);
            int days = Math.max(TrainingSetup.MIN_DAYS, chosen + offset);
            base = ProgramBuilder.schedule(days);
            workoutType = days <= 3 ? WorkoutType.FBW : days == 4 ? WorkoutType.UPPER_LOWER : WorkoutType.PPL;
            belowLightest = chosen + offset < TrainingSetup.MIN_DAYS;
        }
        String[] schedule = applyConstraint(base, constraint, reasons, lang);
        int sessions = (int) java.util.Arrays.stream(schedule).filter(s -> !REST.equals(s)).count();

        // nutrition -> training: energy availability sets how much volume can be recovered from
        double intensity = 0.5;
        if (input.goal() == Goal.LOSE) {
            intensity -= 0.3;
            reasons.add(
                lang.pick(
                    "You are eating below maintenance, which limits recovery, so each exercise has fewer sets.",
                    "你吃得比维持热量少，恢复能力有限，所以每个动作的组数少一些。"
                )
            );
        } else if (input.goal() == Goal.GAIN) {
            intensity += 0.25;
            reasons.add(
                lang.pick(
                    "You are eating above maintenance, which supports extra work, so each exercise has more sets.",
                    "你吃得比维持热量多，能承受更多训练量，所以每个动作的组数多一些。"
                )
            );
        }
        if (input.age() >= 50) {
            intensity -= 0.1;
        }
        if (belowLightest) {
            intensity -= 0.2;
        }
        if (state.recoveryWeek()) {
            intensity -= 0.2;
        }
        intensity = Math.max(0.1, Math.min(0.9, intensity));

        // --- training -> nutrition: a training day gets what its session costs, taken from rest days
        int sessionKcal = (int) Math.round(4.5 * input.weightKg() * (0.75 + 0.5 * intensity));
        int restDays = 7 - sessions;
        double trainingCalories = target + sessionKcal * restDays / 7.0;
        double restCalories = target - sessionKcal * sessions / 7.0;
        if (sessions > 0 && restCalories < floor) {
            restCalories = floor;
            trainingCalories = (7 * target - restDays * restCalories) / sessions;
        }
        if (sessions > 0) {
            int dayDifference = (int) Math.round(trainingCalories - restCalories);
            reasons.add(
                lang.format(
                    "Training days have about %d kcal more than rest days, as carbohydrate, to fuel and recover from the session.",
                    "训练日比休息日多约 %d kcal，以碳水为主，用来支撑训练和恢复。",
                    roundTo(dayDifference, 10)
                )
            );
        }

        // --- macros
        double referenceWeight = Math.min(input.weightKg(), 27 * Math.pow(input.heightCm() / 100, 2));
        double proteinPerKg =
            switch (input.goal()) {
                case LOSE -> 2.0;
                case GAIN -> 1.8;
                default -> 1.6;
            };
        if (input.dietPref() == DietPref.HIGH_PROTEIN) {
            proteinPerKg += 0.2;
        }
        if (sessions >= 5) {
            proteinPerKg += 0.2;
        } else if (sessions == 4) {
            proteinPerKg += 0.1;
        }
        proteinPerKg = Math.min(proteinPerKg, 2.4);
        double protein = Math.min(referenceWeight * proteinPerKg, 0.35 * restCalories / 4);
        reasons.add(
            lang.format(
                "Protein is set at %.1f g per kg for your goal and %d training sessions a week.",
                "按你的目标和每周 %2$d 次训练，蛋白质定为每公斤体重 %1$.1f g。",
                protein / referenceWeight,
                sessions
            )
        );

        double fat = Math.max(0.28 * target / 9, 0.6 * referenceWeight);

        List<DayTarget> days = new ArrayList<>();
        double carbsTotal = 0;
        for (int day = 0; day < 7; day++) {
            boolean training = !REST.equals(schedule[day]);
            double calories = training ? trainingCalories : restCalories;
            double carbs = Math.max(0, (calories - 4 * protein - 9 * fat) / 4);
            carbsTotal += carbs;
            days.add(
                new DayTarget(
                    day,
                    training,
                    schedule[day],
                    roundTo((int) Math.round(calories), 10),
                    (int) Math.round(protein),
                    (int) Math.round(carbs),
                    (int) Math.round(fat)
                )
            );
        }

        PlanDetails details = new PlanDetails(
            formulaMaintenance,
            maintenance,
            adjustment,
            offset,
            sessions,
            sessionKcal,
            List.copyOf(days),
            List.copyOf(reasons),
            state.recoveryWeek(),
            constraint == null || constraint.isEmpty() ? null : constraint,
            null,
            null,
            input.weightKg(),
            state.learned()
        );
        return new PlanTargets(
            roundTo((int) Math.round(target), 10),
            round1(protein),
            round1(carbsTotal / 7),
            round1(fat),
            workoutType,
            Math.round(intensity * 100) / 100.0,
            details
        );
    }

    /**
     * The week's schedule after leaving out a body area and capping the number of sessions.
     * Sessions are dropped from the end of the week, which keeps a split's sessions in order.
     */
    private static String[] applyConstraint(String[] base, WeekConstraint constraint, List<String> reasons, Lang lang) {
        String[] schedule = base.clone();
        if (constraint == null || constraint.isEmpty()) {
            return schedule;
        }

        if (WeekConstraint.LOWER.equals(constraint.avoid()) || WeekConstraint.UPPER.equals(constraint.avoid())) {
            boolean avoidLower = WeekConstraint.LOWER.equals(constraint.avoid());
            List<String> dropped = avoidLower ? List.of("Legs", "Lower") : List.of("Push", "Pull", "Upper");
            for (int day = 0; day < schedule.length; day++) {
                if (dropped.contains(schedule[day])) {
                    schedule[day] = REST;
                } else if ("FullBody".equals(schedule[day])) {
                    schedule[day] = avoidLower ? "Upper" : "Lower";
                }
            }
            reasons.add(
                avoidLower
                    ? lang.pick("This week only, as you asked: no lower-body training.", "按你的要求，本周不练下肢。")
                    : lang.pick("This week only, as you asked: no upper-body training.", "按你的要求，本周不练上肢。")
            );
        }

        if (constraint.maxSessions() != null) {
            int allowed = Math.max(0, constraint.maxSessions());
            int kept = 0;
            for (int day = 0; day < schedule.length; day++) {
                if (!REST.equals(schedule[day]) && ++kept > allowed) {
                    schedule[day] = REST;
                }
            }
            if (kept > allowed) {
                reasons.add(
                    lang.format(
                        allowed == 1 ? "This week only, as you asked: %d training session." : "This week only, as you asked: %d training sessions.",
                        "按你的要求，本周只练 %d 次。",
                        allowed
                    )
                );
            }
        }

        // a session moved to a rest day: the day's training and its food targets go with it
        for (WeekConstraint.Move move : constraint.moves()) {
            if (canMove(schedule, move)) {
                schedule[move.to()] = schedule[move.from()];
                schedule[move.from()] = REST;
                reasons.add(
                    lang.format(
                        "This week only, as you asked: %s's session moves to %s.",
                        "按你的要求，本周%s的训练挪到%s。",
                        lang.day(move.from()),
                        lang.day(move.to())
                    )
                );
            }
        }
        return schedule;
    }

    /** A move takes a day with a session to a rest day of the same week. */
    public static boolean canMove(String[] schedule, WeekConstraint.Move move) {
        return move.from() >= 0 &&
            move.from() < 7 &&
            move.to() >= 0 &&
            move.to() < 7 &&
            move.from() != move.to() &&
            !REST.equals(schedule[move.from()]) &&
            REST.equals(schedule[move.to()]);
    }

    /** Mifflin-St Jeor resting energy expenditure. */
    static double bmr(PlanInput input) {
        return 10 * input.weightKg() + 6.25 * input.heightCm() - 5 * input.age() + (input.male() ? 5 : -161);
    }

    private static double activityFactor(PlanInput input) {
        return switch (input.activityLevel()) {
            case SEDENTARY -> 1.2;
            case LIGHT -> 1.375;
            case MODERATE -> 1.55;
            case ACTIVE -> 1.725;
            case VERY_ACTIVE -> 1.9;
        };
    }

    // ------------------------------------------------------------------ learning from logs

    /**
     * Update what is known about a user from how the previous plan went.
     *
     * @param previous the details of the plan that was being followed
     * @param previousCreatedAt when that plan was created
     * @param logs the user's tracking entries, any order
     */
    public static AdaptiveState adapt(PlanDetails previous, Instant previousCreatedAt, List<LogEntry> logs, Instant now) {
        return adapt(previous, previousCreatedAt, logs, now, Lang.EN);
    }

    /** As above, with the explanations written in the given language. */
    public static AdaptiveState adapt(
        PlanDetails previous,
        Instant previousCreatedAt,
        List<LogEntry> logs,
        Instant now,
        Lang lang
    ) {
        int adjustment = previous.calorieAdjustmentKcal();
        int offset = previous.trainingOffset();
        Learned learned = previous.learned();

        if (!hasRunItsWeek(previousCreatedAt, now)) {
            // Regenerated mid-week: nothing new to learn yet, keep what we know.
            return new AdaptiveState(adjustment, offset, previous.recoveryWeek(), List.of(), learned);
        }

        List<String> reasons = new ArrayList<>();
        LocalDate today = LocalDate.ofInstant(now, java.time.ZoneOffset.UTC);

        // --- the scale (and the food log) correct the maintenance estimate
        LocalDate started = LocalDate.ofInstant(previousCreatedAt, java.time.ZoneOffset.UTC);
        // Against the plan's targets, not the food log: what the targets have to be for this
        // user, eating the way they do, to get the intended change (simulation E).
        EnergyModel.Estimate estimate = energyEstimate(previous, started, logs, today, false);
        if (estimate != null) {
            learned = estimate.learned();
        }
        if (estimate != null && estimate.trendReady()) {
            int formula = previous.formulaMaintenanceKcal();
            int most = Math.max(MAX_CALORIE_ADJUSTMENT, (int) (MAX_ADJUSTMENT_SHARE * formula));
            int wanted = clamp((int) Math.round(estimate.maintenanceKcal() - formula), -most, most);
            Hold hold = wanted < adjustment ? holdCut(previous, started, logs, today, wanted) : null;
            int allowed = wanted;
            if (hold != null) {
                // a food log can show that earlier cuts went too far; having no log can't
                allowed = Math.max(wanted, hold.overKcal() == null ? Math.min(adjustment, hold.lowest()) : hold.lowest());
            }
            double gap = allowed - adjustment;
            // a gap well inside the estimate's own uncertainty is not worth moving targets for
            double deadband = Math.max(MIN_CALORIE_STEP, UNCERTAINTY_DEADBAND * estimate.maintenanceSdKcal());
            int step = Math.abs(gap) >= deadband ? clamp((int) gap, -MAX_WEEKLY_CALORIE_STEP, MAX_WEEKLY_CALORIE_STEP) : 0;
            adjustment += step;
            boolean backUp = hold != null && step > 0;
            if (step != 0 && !backUp) {
                reasons.add(maintenanceReason(estimate, step, lang));
            }
            if (backUp || (hold != null && allowed - wanted >= MIN_CALORIE_STEP)) {
                reasons.add(hold.reason(backUp ? step : 0, lang));
            }
        }

        // --- completed sessions move the training load
        boolean tracksWorkouts = logs.stream().anyMatch(l -> l.completedWorkout() && !l.date().isBefore(today.minusDays(TREND_WINDOW_DAYS)));
        if (tracksWorkouts && previous.sessionsPerWeek() > 0) {
            long completed = logs
                .stream()
                .filter(l -> l.completedWorkout() && l.date().isAfter(today.minusDays(7)) && !l.date().isAfter(today))
                .count();
            double rate = (double) completed / previous.sessionsPerWeek();
            if (rate < 0.5 && offset > MIN_TRAINING_OFFSET) {
                offset--;
                reasons.add(
                    lang.format(
                        "You completed %d of %d planned sessions last week, so this week's training is lighter and easier to fit in.",
                        "上周计划 %2$d 次训练，你完成了 %1$d 次，所以本周训练轻一些、更容易安排。",
                        completed,
                        previous.sessionsPerWeek()
                    )
                );
            } else if (rate >= 1.0 && offset < 0) {
                offset++;
                reasons.add(lang.pick("You completed every planned session last week, so your training steps back up.", "上周的训练全部完成，本周训练量回升一档。"));
            }
        }

        // --- feeling run down on several days calls for a lighter week
        long runDownDays = logs.stream().filter(l -> l.runDown() && l.date().isAfter(today.minusDays(7)) && !l.date().isAfter(today)).count();
        boolean recoveryWeek = runDownDays >= RUN_DOWN_DAYS_FOR_RECOVERY;
        if (recoveryWeek) {
            reasons.add(
                lang.format(
                    "You felt tired or stressed on %d days last week, so this week's sessions have fewer sets to help you recover.",
                    "上周有 %d 天你觉得累或压力大，所以本周每次训练的组数少一些，帮你恢复。",
                    runDownDays
                )
            );
        }

        return new AdaptiveState(adjustment, offset, recoveryWeek, List.copyOf(reasons), learned);
    }

    // ------------------------------------------------------------------ the scale, the bar and the plate together

    /** Losing more than this share of body weight a week costs muscle: the deficit is eased. */
    static final double FAST_LOSS_SHARE = 0.01;
    /** Gaining more than this share a week, with no lift going up, is mostly fat: the surplus is trimmed. */
    static final double FAST_GAIN_SHARE = 0.005;
    static final int FAST_LOSS_EASE_KCAL = 100;
    static final int STRENGTH_LOSS_EASE_KCAL = 150;
    static final int SLOW_GAIN_TRIM_KCAL = 100;

    /**
     * The weekly update looked at weight alone; this looks at weight, strength and food together
     * and corrects what weight alone gets wrong. Runs after {@link #adapt} on a plan that has run
     * its week. Every change adds a reason.
     *
     * <ul>
     *   <li>Losing: more than 1% of body weight a week eases the deficit by at least 100 kcal.
     *   <li>Losing: most main lifts falling means too big a deficit or too little recovery: 150 kcal
     *       more and one step lighter training.
     *   <li>Gaining: more than 0.5% a week with no lift going up trims the surplus by 100 kcal.
     * </ul>
     *
     * @param trendKgPerWeek the weight trend, or null when there is none yet
     * @param weightKg the latest body weight
     */
    public static AdaptiveState crossCheck(
        AdaptiveState state,
        Goal goal,
        Double trendKgPerWeek,
        double weightKg,
        BodySignals signals,
        int previousAdjustment,
        Lang lang
    ) {
        int adjustment = state.calorieAdjustmentKcal();
        int offset = state.trainingOffset();
        List<String> reasons = new ArrayList<>(state.reasons());

        if (goal == Goal.LOSE && trendKgPerWeek != null && weightKg > 0 && -trendKgPerWeek > FAST_LOSS_SHARE * weightKg) {
            int wanted = clamp(previousAdjustment + FAST_LOSS_EASE_KCAL, -MAX_CALORIE_ADJUSTMENT, MAX_CALORIE_ADJUSTMENT);
            if (wanted > adjustment) {
                adjustment = wanted;
                reasons.add(
                    lang.format(
                        "You lost %.1f%% of your body weight in a week. Above 1%% more of it tends to be muscle, so your calories go up %d kcal.",
                        "体重一周降了 %.1f%%。超过 1%% 时掉的更多是肌肉，所以热量目标上调 %d kcal。",
                        100 * -trendKgPerWeek / weightKg,
                        adjustment - previousAdjustment
                    )
                );
            }
        }
        if (goal == Goal.LOSE && signals.strengthFalling()) {
            int before = adjustment;
            adjustment = clamp(adjustment + STRENGTH_LOSS_EASE_KCAL, -MAX_CALORIE_ADJUSTMENT, MAX_CALORIE_ADJUSTMENT);
            boolean lighter = offset > MIN_TRAINING_OFFSET;
            if (lighter) {
                offset--;
            }
            if (adjustment > before || lighter) {
                reasons.add(
                    lang.format(
                        "%d of your %d main lifts dropped over four weeks. While losing weight that usually means too big a deficit or too little recovery: %d kcal more a day and a slightly lighter week.",
                        "近四周 %2$d 个主项里有 %1$d 个力量下降。减脂期出现这种情况，通常是热量缺口太大或恢复不够：每天多吃 %3$d kcal，本周训练稍轻一些。",
                        signals.liftsDown(),
                        signals.liftsTracked(),
                        adjustment - before
                    )
                );
            }
        }
        // Losing slower than planned while the waist shrinks and the lifts hold is fat going and muscle
        // coming: the scale undersells it. Cutting calories would only cost the muscle.
        if (goal == Goal.LOSE && adjustment < previousAdjustment && signals.waistDown() && !signals.strengthFalling()) {
            int cut = previousAdjustment - adjustment;
            adjustment = previousAdjustment;
            reasons.add(
                lang.format(
                    "Your weight is moving slower than planned, but your waist is down %.1f cm in four weeks and your lifts are holding: that is fat going while muscle comes. Your calories stay where they were rather than dropping %d kcal.",
                    "体重降得比计划慢，但四周腰围小了 %.1f cm，力量也保持住了：这是脂肪在减、肌肉在长。热量维持不变，不再下调 %d kcal。",
                    -signals.waistChangeCm(),
                    cut
                )
            );
        }
        boolean trimmedForGain = false;
        if (goal == Goal.GAIN && signals.waistUpFast()) {
            int before = adjustment;
            adjustment = clamp(adjustment - SLOW_GAIN_TRIM_KCAL, -MAX_CALORIE_ADJUSTMENT, MAX_CALORIE_ADJUSTMENT);
            if (adjustment < before) {
                trimmedForGain = true;
                reasons.add(
                    lang.format(
                        "Your waist grew %.1f cm in four weeks, so more of what you are gaining is fat than it should be: %d kcal less a day.",
                        "四周腰围涨了 %.1f cm，增重里脂肪占比偏多：每天少吃 %d kcal。",
                        signals.waistChangeCm(),
                        before - adjustment
                    )
                );
            }
        }
        if (
            !trimmedForGain &&
            goal == Goal.GAIN &&
            trendKgPerWeek != null &&
            weightKg > 0 &&
            trendKgPerWeek > FAST_GAIN_SHARE * weightKg &&
            signals.liftsTracked() >= 2 &&
            signals.liftsUp() == 0
        ) {
            int before = adjustment;
            adjustment = clamp(adjustment - SLOW_GAIN_TRIM_KCAL, -MAX_CALORIE_ADJUSTMENT, MAX_CALORIE_ADJUSTMENT);
            if (adjustment < before) {
                reasons.add(
                    lang.format(
                        "You gained %.1f kg in a week but none of your main lifts went up, so more of it is fat than muscle: %d kcal less a day.",
                        "体重一周涨了 %.1f kg，但主项力量都没涨，多出来的更可能是脂肪：每天少吃 %d kcal。",
                        trendKgPerWeek,
                        before - adjustment
                    )
                );
            }
        }
        return new AdaptiveState(adjustment, offset, state.recoveryWeek(), List.copyOf(reasons), state.learned());
    }

    /** Days of food logs, of the last four weeks, that say whether somebody eats what the plan says. */
    static final int FOOD_DAYS_TO_TELL = 8;
    /** Food logs that average this much over plan say the plan isn't what is being eaten, kcal. */
    static final int OVER_PLAN_KCAL = 75;
    /** Without a food log, targets are cut to this share under the formula and no further. */
    static final double CUT_WITHOUT_LOG_SHARE = 0.05;

    /**
     * Why targets are not cut further.
     *
     * @param lowest the lowest adjustment allowed
     * @param overKcal how much more than planned was eaten on logged days, or null without a food log
     */
    record Hold(int lowest, Integer overKcal) {
        String reason(int raisedKcal, Lang lang) {
            if (raisedKcal > 0) {
                return lang.format(
                    "On the days you logged you ate about %d kcal more than planned, so you burn more than the scale alone suggested. Your target goes up by %d kcal.",
                    "记录饮食的日子里，你平均比计划多吃约 %d kcal，说明你的消耗比只看体重推算的高。热量目标上调 %d kcal。",
                    roundTo(overKcal, 10),
                    raisedKcal
                );
            }
            return overKcal == null
                ? lang.pick(
                    "Your weight moves slower than planned. That can be because you burn less than estimated or because you eat more than planned, and the scale alone can't tell. So your calories aren't cut further yet: log your food on a few days this week and the next update will know.",
                    "体重变化比计划慢，可能是你消耗得比估算少，也可能是吃得比计划多，只看体重分不出来。所以先不再往下减热量：这周记几天饮食，下次更新就能判断。"
                )
                : lang.format(
                    "On the days you logged you ate about %d kcal more than planned, which explains why your weight moves slower. What you burn hasn't dropped, so your target isn't cut for it.",
                    "记录饮食的日子里，你平均比计划多吃约 %d kcal，体重变化慢主要是这个原因。你的消耗并没有变低，所以不会因此再压低热量目标。",
                    roundTo(overKcal, 10)
                );
        }
    }

    /**
     * Weight that moves slower than planned means that the user burns less than thought, or eats more.
     * Cutting the target is right for the first and, for the second, sets a target ever further from
     * how they live. The food log tells them apart; without one, cuts stop early and we ask for it.
     */
    private static Hold holdCut(PlanDetails plan, LocalDate started, List<LogEntry> logs, LocalDate today, int wanted) {
        Function<LocalDate, Double> planned = EnergyModel.plannedFrom(plan, started);
        List<LogEntry> logged = logs
            .stream()
            .filter(l -> l.loggedKcal() != null && l.date().isAfter(today.minusDays(TREND_WINDOW_DAYS)) && planned.apply(l.date()) != null)
            .toList();
        if (logged.size() < FOOD_DAYS_TO_TELL) {
            return new Hold((int) Math.round(-CUT_WITHOUT_LOG_SHARE * plan.formulaMaintenanceKcal()), null);
        }
        double over = logged.stream().mapToDouble(l -> l.loggedKcal() - planned.apply(l.date())).average().orElse(0);
        if (over <= OVER_PLAN_KCAL) {
            return null;
        }
        EnergyModel.Estimate real = energyEstimate(plan, started, logs, today, true);
        return new Hold((int) Math.round(real.maintenanceKcal() - plan.formulaMaintenanceKcal()), (int) Math.round(over));
    }

    /** Targets are being held because there is too little food logged to know why weight moves slowly. */
    public static boolean foodLogWouldTell(PlanDetails plan, List<LogEntry> logs, LocalDate today) {
        long logged = logs.stream().filter(l -> l.loggedKcal() != null && l.date().isAfter(today.minusDays(TREND_WINDOW_DAYS))).count();
        return logged < FOOD_DAYS_TO_TELL &&
            plan.learned() != null &&
            plan.learned().maintenanceKcal() - plan.maintenanceKcal() <= -OVER_PLAN_KCAL &&
            plan.calorieAdjustmentKcal() < 0;
    }

    /**
     * What was learned, carried over to a changed profile. The learned correction made up for the
     * old formula; put on top of a formula that has since been put right, it would count twice.
     */
    public static AdaptiveState rebased(AdaptiveState state, PlanDetails previous, PlanInput input) {
        int formula = (int) Math.round(bmr(input) * activityFactor(input));
        double jump = previous.weightKg() == null
            ? 0
            : EnergyModel.formulaJump(
                new EnergyModel.Known(null, previous.formulaMaintenanceKcal(), previous.weightKg(), null),
                new EnergyModel.Known(null, formula, input.weightKg(), null)
            );
        if (jump == 0 || state.learned() == null) {
            return state;
        }
        Learned l = state.learned();
        double[] after = EnergyModel.afterProfileChange(l.maintenanceKcal(), l.sdKcal(), jump, previous.formulaMaintenanceKcal());
        int kept = (int) Math.round(after[0] - l.maintenanceKcal() - jump);
        return new AdaptiveState(
            state.calorieAdjustmentKcal() + kept,
            state.trainingOffset(),
            state.recoveryWeek(),
            state.reasons(),
            new Learned((int) Math.round(after[0]), (int) Math.round(after[1]), l.weightKg())
        );
    }

    /** The energy model over a user's logs, with the plan's targets for the days without a food log. */
    public static EnergyModel.Estimate energyEstimate(PlanDetails plan, List<LogEntry> logs, LocalDate today) {
        return energyEstimate(plan, null, logs, today, true);
    }

    /**
     * @param started the day the plan started, or null to use its targets for every day
     * @param useFoodLog take intake from the food log where there is one; otherwise every day is
     *     read as the plan's target
     */
    public static EnergyModel.Estimate energyEstimate(PlanDetails plan, LocalDate started, List<LogEntry> logs, LocalDate today, boolean useFoodLog) {
        List<EnergyModel.Day> days = logs
            .stream()
            .map(l -> new EnergyModel.Day(l.date(), l.weightKg(), useFoodLog ? l.loggedKcal() : null))
            .toList();
        EnergyModel.Past past = EnergyModel.pastOf(plan, started);
        return EnergyModel.estimate(days, useFoodLog ? past.formulaOnly() : past, plan.formulaMaintenanceKcal(), today, EnergyModel.WINDOW_DAYS);
    }

    /**
     * What was really lost or gained a week, kg: the weight trend without the water that a change of
     * diet moves, which in the first two weeks would look like losing too fast. Null when there are
     * too few weigh-ins to tell.
     */
    public static Double weeklyTissueChange(PlanDetails plan, LocalDate started, List<LogEntry> logs, LocalDate today) {
        EnergyModel.Estimate estimate = energyEstimate(plan, started, logs, today, false);
        return estimate == null || !estimate.trendReady() ? null : estimate.tissueWeeklyKg();
    }

    private static String maintenanceReason(EnergyModel.Estimate e, int step, Lang lang) {
        int maintenance = (int) Math.round(e.maintenanceKcal() / 10.0) * 10;
        boolean withFood = e.loggedDays() >= 7;
        String en = withFood
            ? "Your weigh-ins and food log put your real maintenance at about %d kcal a day, against %d from the formula, so the estimate used was %s by %d kcal."
            : "Your weigh-ins, read against your targets, put your real maintenance at about %d kcal a day, against %d from the formula, so the estimate used was %s by %d kcal.";
        String zh = withFood
            ? "根据你的称重和饮食记录，你的实际维持热量约 %d kcal/天（公式估算 %d），所以采用的估算%s了 %d kcal。"
            : "根据你的称重和计划目标推算，你的实际维持热量约 %d kcal/天（公式估算 %d），所以采用的估算%s了 %d kcal。";
        String direction = step > 0 ? lang.pick("raised", "上调") : lang.pick("lowered", "下调");
        return lang.format(en, zh, maintenance, (int) Math.round(e.formulaKcal()), direction, Math.abs(step));
    }

    /**
     * Whether a plan has been followed long enough for its results to mean something.
     */
    public static boolean hasRunItsWeek(Instant createdAt, Instant now) {
        return Duration.between(createdAt, now).compareTo(MIN_PLAN_AGE) >= 0;
    }

    /**
     * What the user logged over the last seven days, against what the plan asked for.
     */
    public static WeekSummary summarize(PlanDetails previous, List<LogEntry> logs, Instant now) {
        LocalDate today = LocalDate.ofInstant(now, java.time.ZoneOffset.UTC);
        List<LogEntry> lastWeek = logs.stream().filter(l -> l.date().isAfter(today.minusDays(7)) && !l.date().isAfter(today)).toList();
        return new WeekSummary(
            (int) lastWeek.stream().filter(LogEntry::completedWorkout).count(),
            previous.sessionsPerWeek(),
            (int) lastWeek.stream().filter(l -> l.weightKg() != null).count(),
            weeklyWeightTrend(logs, today)
        );
    }

    /**
     * Least-squares weight trend in kg per week over the recent window, or null when there are
     * too few weigh-ins, or they are too close together, to tell a trend from daily fluctuation.
     */
    public static Double weeklyWeightTrend(List<LogEntry> logs, LocalDate today) {
        List<LogEntry> points = logs
            .stream()
            .filter(l -> l.weightKg() != null && !l.date().isBefore(today.minusDays(TREND_WINDOW_DAYS)) && !l.date().isAfter(today))
            .sorted(Comparator.comparing(LogEntry::date))
            .toList();
        if (points.size() < MIN_WEIGH_INS) {
            return null;
        }
        LocalDate first = points.get(0).date();
        if (ChronoUnit.DAYS.between(first, points.get(points.size() - 1).date()) < MIN_TREND_SPAN_DAYS) {
            return null;
        }

        double meanX = 0;
        double meanY = 0;
        for (LogEntry p : points) {
            meanX += ChronoUnit.DAYS.between(first, p.date());
            meanY += p.weightKg();
        }
        meanX /= points.size();
        meanY /= points.size();

        double sxy = 0;
        double sxx = 0;
        for (LogEntry p : points) {
            double dx = ChronoUnit.DAYS.between(first, p.date()) - meanX;
            sxy += dx * (p.weightKg() - meanY);
            sxx += dx * dx;
        }
        return sxx == 0 ? null : sxy / sxx * 7;
    }

    // ------------------------------------------------------------------ helpers

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static int roundTo(int value, int step) {
        return Math.round((float) value / step) * step;
    }

    private static double round1(double value) {
        return Math.round(value * 10) / 10.0;
    }
}
