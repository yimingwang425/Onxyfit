package com.yxw1268.fyp.service.plan;

import com.yxw1268.fyp.domain.enumeration.ActivityLevel;
import com.yxw1268.fyp.domain.enumeration.DietPref;
import com.yxw1268.fyp.domain.enumeration.Goal;

/**
 * The parts of a user profile the plan is computed from.
 *
 * @param trainingDays the training days a week the user chose, or null to derive them from their activity level
 * @param lang the language the plan's explanations are written in
 * @param goalNote why the goal here is not the one the user asked for (see SafeGoal), or null
 */
public record PlanInput(
    int age,
    double heightCm,
    double weightKg,
    boolean male,
    ActivityLevel activityLevel,
    Goal goal,
    DietPref dietPref,
    Integer trainingDays,
    Lang lang,
    String goalNote
) {
    public PlanInput {
        lang = lang == null ? Lang.EN : lang;
    }

    public PlanInput(
        int age,
        double heightCm,
        double weightKg,
        boolean male,
        ActivityLevel activityLevel,
        Goal goal,
        DietPref dietPref,
        Integer trainingDays,
        Lang lang
    ) {
        this(age, heightCm, weightKg, male, activityLevel, goal, dietPref, trainingDays, lang, null);
    }

    public PlanInput(
        int age,
        double heightCm,
        double weightKg,
        boolean male,
        ActivityLevel activityLevel,
        Goal goal,
        DietPref dietPref,
        Integer trainingDays
    ) {
        this(age, heightCm, weightKg, male, activityLevel, goal, dietPref, trainingDays, Lang.EN, null);
    }

    public PlanInput(int age, double heightCm, double weightKg, boolean male, ActivityLevel activityLevel, Goal goal, DietPref dietPref) {
        this(age, heightCm, weightKg, male, activityLevel, goal, dietPref, null, Lang.EN, null);
    }
}
