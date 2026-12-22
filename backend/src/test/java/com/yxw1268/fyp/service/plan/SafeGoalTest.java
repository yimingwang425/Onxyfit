package com.yxw1268.fyp.service.plan;

import static org.assertj.core.api.Assertions.assertThat;

import com.yxw1268.fyp.domain.UserProfile;
import com.yxw1268.fyp.domain.enumeration.ActivityLevel;
import com.yxw1268.fyp.domain.enumeration.DietPref;
import com.yxw1268.fyp.domain.enumeration.Goal;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class SafeGoalTest {

    private static UserProfile profile(int age, double kg, Goal goal) {
        return new UserProfile().age(age).heightCm(new BigDecimal(170)).weightKg(BigDecimal.valueOf(kg)).goal(goal);
    }

    @Test
    void anAdultMayLoseWeight() {
        SafeGoal safe = SafeGoal.of(profile(18, 70, Goal.LOSE));
        assertThat(safe.goal()).isEqualTo(Goal.LOSE);
        assertThat(safe.held()).isNull();
        assertThat(SafeGoal.note(profile(18, 70, Goal.LOSE))).isNull();
    }

    @Test
    void aMinorHoldsTheirWeightAndMayStillGain() {
        assertThat(SafeGoal.of(profile(17, 90, Goal.LOSE))).isEqualTo(new SafeGoal(Goal.MAINTAIN, SafeGoal.Held.AGE));
        assertThat(SafeGoal.of(profile(17, 60, Goal.GAIN)).goal()).isEqualTo(Goal.GAIN);
        assertThat(SafeGoal.note(profile(17, 60, Goal.GAIN))).isNull();
    }

    @Test
    void careModeAndALowWeightTurnWeightLossOff() {
        UserProfile care = profile(30, 80, Goal.LOSE);
        care.setCareMode(true);
        assertThat(SafeGoal.of(care)).isEqualTo(new SafeGoal(Goal.MAINTAIN, SafeGoal.Held.CARE));
        // 170 cm: 53.5 kg is a BMI of 18.5
        assertThat(SafeGoal.of(profile(30, 53, Goal.LOSE)).held()).isEqualTo(SafeGoal.Held.UNDERWEIGHT);
        assertThat(SafeGoal.of(profile(30, 54, Goal.LOSE)).held()).isNull();
        care.setLocale("zh");
        assertThat(SafeGoal.note(care)).contains("不会减少热量");
    }

    /** The floor, over every body the app accepts: never below resting needs, 1500 (men) or 1200 (women). */
    @Test
    void noPlanGoesBelowTheFloorOrCutsMoreThanAFifth() {
        for (boolean male : new boolean[] { true, false }) {
            for (int age : new int[] { 18, 30, 50, 70, 100 }) {
                for (double cm : new double[] { 140, 155, 170, 185, 200 }) {
                    for (double kg : new double[] { 40, 55, 70, 90, 130, 200 }) {
                        for (ActivityLevel activity : ActivityLevel.values()) {
                            PlanInput input = new PlanInput(age, cm, kg, male, activity, Goal.LOSE, DietPref.BALANCED);
                            PlanInput keep = new PlanInput(age, cm, kg, male, activity, Goal.MAINTAIN, DietPref.BALANCED);
                            PlanTargets targets = PlanEngine.build(input, AdaptiveState.INITIAL);
                            int maintenance = PlanEngine.build(keep, AdaptiveState.INITIAL).caloriesKcal();
                            int floor = male ? 1500 : 1200;
                            assertThat(targets.caloriesKcal()).isGreaterThanOrEqualTo(floor - 25);
                            assertThat(targets.caloriesKcal()).isGreaterThanOrEqualTo((int) (0.8 * maintenance) - 50);
                            targets.details().days().forEach(d -> assertThat(d.calories()).isGreaterThanOrEqualTo(floor - 25));
                        }
                    }
                }
            }
        }
    }
}
