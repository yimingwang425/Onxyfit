package com.yxw1268.fyp.service.plan;

import com.yxw1268.fyp.domain.enumeration.ActivityLevel;
import com.yxw1268.fyp.domain.enumeration.DietPref;
import com.yxw1268.fyp.domain.enumeration.Goal;

/**
 * The parts of a user profile the plan is computed from.
 *
 * @param trainingDays the training days a week the user chose, or null to derive them from their activity level
 */
public record PlanInput(
    int age,
    double heightCm,
    double weightKg,
    boolean male,
    ActivityLevel activityLevel,
    Goal goal,
    DietPref dietPref,
    Integer trainingDays
) {
    public PlanInput(int age, double heightCm, double weightKg, boolean male, ActivityLevel activityLevel, Goal goal, DietPref dietPref) {
        this(age, heightCm, weightKg, male, activityLevel, goal, dietPref, null);
    }
}
