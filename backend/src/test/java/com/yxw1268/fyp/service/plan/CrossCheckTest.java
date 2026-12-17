package com.yxw1268.fyp.service.plan;

import static org.assertj.core.api.Assertions.assertThat;

import com.yxw1268.fyp.domain.enumeration.Goal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

/** Weight, strength and food judged together at the weekly update. */
class CrossCheckTest {

    private static final LocalDate D = LocalDate.parse("2026-11-02");
    private static final AdaptiveState UNCHANGED = new AdaptiveState(0, 0, List.of());

    @Test
    void liftsAreJudgedOnTheirFirstAndLastTwoSessions() {
        Map<String, NavigableMap<LocalDate, Double>> lifts = new HashMap<>();
        lifts.put("bench_press", series(80, 79, 78, 76)); // 79.5 -> 77: -3.1%, within noise
        lifts.put("back_squat", series(100, 100, 92, 90)); // -9%: down
        lifts.put("deadlift", series(120, 122, 126, 128)); // +4.9%: up
        lifts.put("ohp", series(40, 41)); // too few sessions
        Map<LocalDate, Double> protein = Map.of(D, 120.0, D.plusDays(1), 140.0, D.plusDays(2), 130.0);
        BodySignals s = BodySignals.of(lifts, protein, 80);
        assertThat(s.liftsTracked()).isEqualTo(3);
        assertThat(s.liftsDown()).isEqualTo(1);
        assertThat(s.liftsUp()).isEqualTo(1);
        assertThat(s.proteinPerKg()).isEqualTo(1.6);
        assertThat(s.proteinDays()).isEqualTo(3);
        assertThat(BodySignals.of(lifts, Map.of(D, 120.0), 80).proteinPerKg()).as("two days are too few").isNull();
    }

    @Test
    void losingMoreThanOnePercentAWeekEasesTheDeficit() {
        // 80 kg losing 1.2 kg a week: 1.5%
        AdaptiveState s = PlanEngine.crossCheck(UNCHANGED, Goal.LOSE, -1.2, 80, BodySignals.NONE, 0, Lang.EN);
        assertThat(s.calorieAdjustmentKcal()).isEqualTo(100);
        assertThat(s.reasons()).singleElement().asString().contains("1.5%").contains("100 kcal");

        // the weight-trend correction already raised it by more: nothing to add, nothing said twice
        AdaptiveState raised = new AdaptiveState(150, 0, List.of("raised"));
        assertThat(PlanEngine.crossCheck(raised, Goal.LOSE, -1.2, 80, BodySignals.NONE, 0, Lang.EN).reasons()).containsExactly("raised");

        // 0.6 kg a week at 80 kg is fine
        assertThat(PlanEngine.crossCheck(UNCHANGED, Goal.LOSE, -0.6, 80, BodySignals.NONE, 0, Lang.EN)).isEqualTo(UNCHANGED);
        // and a fast loss is not this rule's business when the goal is to gain or maintain
        assertThat(PlanEngine.crossCheck(UNCHANGED, Goal.MAINTAIN, -1.2, 80, BodySignals.NONE, 0, Lang.EN)).isEqualTo(UNCHANGED);
    }

    @Test
    void waistChangeIsTheSlopeOverFourWeeks() {
        NavigableMap<LocalDate, Double> waist = new TreeMap<>(Map.of(D, 90.0, D.plusDays(7), 89.6, D.plusDays(14), 89.0, D.plusDays(21), 88.4));
        assertThat(BodySignals.waistChange(waist, D.plusDays(21))).isCloseTo(-2.1, org.assertj.core.api.Assertions.within(0.11));
        // two readings a week apart are too close to call
        assertThat(BodySignals.waistChange(new TreeMap<>(Map.of(D, 90.0, D.plusDays(7), 88.0)), D.plusDays(7))).isNull();
        // and readings older than the window don't count
        assertThat(BodySignals.waistChange(waist, D.plusDays(60))).isNull();
    }

    @Test
    void aShrinkingWaistKeepsCaloriesWhenTheScaleIsSlow() {
        // the weight-trend update wanted to cut 100 kcal
        AdaptiveState cut = new AdaptiveState(-100, 0, List.of("lowered"));
        BodySignals recomp = new BodySignals(3, 0, 1, null, 0, -1.6);
        AdaptiveState s = PlanEngine.crossCheck(cut, Goal.LOSE, -0.1, 80, recomp, 0, Lang.EN);
        assertThat(s.calorieAdjustmentKcal()).isZero();
        assertThat(s.reasons()).hasSize(2).last().asString().contains("1.6 cm").contains("100 kcal");

        // not when the lifts are falling too: then it isn't muscle coming (the strength rule speaks instead)
        BodySignals falling = new BodySignals(3, 2, 0, null, 0, -1.6);
        AdaptiveState f = PlanEngine.crossCheck(cut, Goal.LOSE, -0.1, 80, falling, 0, Lang.EN);
        assertThat(f.calorieAdjustmentKcal()).isEqualTo(-100 + PlanEngine.STRENGTH_LOSS_EASE_KCAL);
        assertThat(f.reasons()).noneMatch(r -> r.contains("waist"));
        // nor with a waist that barely moved
        BodySignals flat = new BodySignals(3, 0, 1, null, 0, -0.5);
        assertThat(PlanEngine.crossCheck(cut, Goal.LOSE, -0.1, 80, flat, 0, Lang.EN).calorieAdjustmentKcal()).isEqualTo(-100);
    }

    @Test
    void aFastGrowingWaistTrimsTheSurplusOnce() {
        BodySignals waistUp = new BodySignals(3, 0, 0, null, 0, 2.4);
        AdaptiveState s = PlanEngine.crossCheck(UNCHANGED, Goal.GAIN, 0.6, 80, waistUp, 0, Lang.ZH);
        // the waist rule and the "no lift going up" rule would both trim: only one does
        assertThat(s.calorieAdjustmentKcal()).isEqualTo(-100);
        assertThat(s.reasons()).singleElement().asString().contains("腰围涨了 2.4 cm");
    }

    @Test
    void mostLiftsFallingWhileLosingMeansMoreFoodAndALighterWeek() {
        BodySignals falling = new BodySignals(3, 2, 0, null, 0);
        AdaptiveState s = PlanEngine.crossCheck(UNCHANGED, Goal.LOSE, -0.5, 80, falling, 0, Lang.ZH);
        assertThat(s.calorieAdjustmentKcal()).isEqualTo(150);
        assertThat(s.trainingOffset()).isEqualTo(-1);
        assertThat(s.reasons()).singleElement().asString().contains("3 个主项里有 2 个力量下降").contains("150 kcal");

        // one lift down is noise; two down but more up is not "falling"
        assertThat(PlanEngine.crossCheck(UNCHANGED, Goal.LOSE, -0.5, 80, new BodySignals(3, 1, 0, null, 0), 0, Lang.EN)).isEqualTo(UNCHANGED);
        assertThat(PlanEngine.crossCheck(UNCHANGED, Goal.LOSE, -0.5, 80, new BodySignals(5, 2, 3, null, 0), 0, Lang.EN)).isEqualTo(UNCHANGED);

        // both at once: too fast and falling
        AdaptiveState both = PlanEngine.crossCheck(UNCHANGED, Goal.LOSE, -1.2, 80, falling, 0, Lang.EN);
        assertThat(both.calorieAdjustmentKcal()).isEqualTo(250);
        assertThat(both.reasons()).hasSize(2);

        // never past the overall limit
        AdaptiveState nearLimit = new AdaptiveState(PlanEngine.MAX_CALORIE_ADJUSTMENT, 0, List.of());
        assertThat(PlanEngine.crossCheck(nearLimit, Goal.LOSE, -0.5, 80, falling, 0, Lang.EN).calorieAdjustmentKcal()).isEqualTo(PlanEngine.MAX_CALORIE_ADJUSTMENT);
    }

    @Test
    void gainingFastWithoutGettingStrongerTrimsTheSurplus() {
        AdaptiveState s = PlanEngine.crossCheck(UNCHANGED, Goal.GAIN, 0.6, 80, new BodySignals(3, 0, 0, null, 0), 0, Lang.EN);
        assertThat(s.calorieAdjustmentKcal()).isEqualTo(-100);
        assertThat(s.reasons()).singleElement().asString().contains("none of your main lifts went up");
        // a lift going up: the weight is doing its job
        assertThat(PlanEngine.crossCheck(UNCHANGED, Goal.GAIN, 0.6, 80, new BodySignals(3, 0, 1, null, 0), 0, Lang.EN)).isEqualTo(UNCHANGED);
        // without lifts to judge by, weight alone decides, as before
        assertThat(PlanEngine.crossCheck(UNCHANGED, Goal.GAIN, 0.6, 80, BodySignals.NONE, 0, Lang.EN)).isEqualTo(UNCHANGED);
    }

    @Test
    void theReportSaysMuscleIsKeptAndHowProteinWent() {
        PlanTargets thisWeek = PlanEngine.build(
            new PlanInput(30, 178, 80, true, com.yxw1268.fyp.domain.enumeration.ActivityLevel.MODERATE, Goal.LOSE, com.yxw1268.fyp.domain.enumeration.DietPref.BALANCED),
            AdaptiveState.INITIAL
        );
        WeekSummary week = new WeekSummary(3, 3, 4, -0.5);
        String report = WeeklyReport.compose(week, List.of(), thisWeek, Lang.EN, Goal.LOSE, new BodySignals(3, 0, 1, 1.4, 5), 80);
        assertThat(report).contains("you are keeping your muscle").contains("protein averaged 1.4 g per kg against a target of");
        assertThat(report).endsWith("workouts.");
        String zh = WeeklyReport.compose(week, List.of(), thisWeek, Lang.ZH, Goal.LOSE, new BodySignals(3, 0, 1, 2.1, 5), 80);
        assertThat(zh).contains("肌肉在保住").contains("达标").startsWith("上周").contains("。本周：").doesNotContain("。 ");
        // nothing to add: the plain report
        assertThat(WeeklyReport.compose(week, List.of(), thisWeek, Lang.EN, Goal.LOSE, BodySignals.NONE, 80))
            .isEqualTo(WeeklyReport.compose(week, List.of(), thisWeek, Lang.EN));
    }

    private static NavigableMap<LocalDate, Double> series(double... values) {
        NavigableMap<LocalDate, Double> m = new TreeMap<>();
        for (int i = 0; i < values.length; i++) m.put(D.plusDays(3L * i), values[i]);
        return m;
    }
}
