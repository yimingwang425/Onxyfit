package com.yxw1268.fyp.service.plan;

import com.yxw1268.fyp.domain.UserProfile;
import com.yxw1268.fyp.domain.enumeration.Goal;

/**
 * The goal a plan may actually work toward. Losing weight is off for anyone under 18, during
 * pregnancy or with a history of an eating disorder, and at a body weight already below the healthy
 * range: their plan holds their weight instead, whatever goal is stored. Everything that reads a
 * goal to decide on calories goes through here, so no screen, assistant or old profile gets round it.
 *
 * @param held why losing weight is off, or null when it is allowed. Set whatever the goal is, so the
 *             app can leave the option out.
 */
public record SafeGoal(Goal goal, Held held) {
    public enum Held {
        AGE,
        CARE,
        UNDERWEIGHT,
    }

    /** Below this age the app has no weight loss. */
    public static final int ADULT_AGE = 18;
    /** The lower end of the healthy range (WHO); the same for the lower Asian cut-offs. */
    public static final double MIN_HEALTHY_BMI = 18.5;

    public static SafeGoal of(UserProfile profile) {
        Held held = null;
        if (profile.getAge() != null && profile.getAge() < ADULT_AGE) {
            held = Held.AGE;
        } else if (Boolean.TRUE.equals(profile.getCareMode())) {
            held = Held.CARE;
        } else if (profile.getHeightCm() != null && profile.getWeightKg() != null) {
            double metres = profile.getHeightCm().doubleValue() / 100;
            if (metres > 0 && profile.getWeightKg().doubleValue() / (metres * metres) < MIN_HEALTHY_BMI) {
                held = Held.UNDERWEIGHT;
            }
        }
        Goal wanted = profile.getGoal();
        return new SafeGoal(held != null && wanted == Goal.LOSE ? Goal.MAINTAIN : wanted, held);
    }

    /** Why this plan holds the user's weight when they asked to lose it, or null when it does what they asked. */
    public static String note(UserProfile profile) {
        SafeGoal safe = of(profile);
        if (safe.goal() == profile.getGoal()) {
            return null;
        }
        Lang lang = Lang.of(profile.getLocale());
        return switch (safe.held()) {
            case AGE -> lang.pick(
                "Weight loss is for adults only, so this plan covers what your body needs and builds fitness.",
                "减重功能只对成年人开放，所以这份计划会吃够身体需要的量，重点放在提升体能。"
            );
            case CARE -> lang.pick(
                "This plan doesn't cut calories, because of what you told us about your health. Please follow your doctor's advice first.",
                "根据你填写的健康情况，这份计划不会减少热量。请以医生的建议为准。"
            );
            case UNDERWEIGHT -> lang.pick(
                "Your weight is already below the healthy range for your height, so this plan holds it instead of cutting calories.",
                "你的体重已经低于对应身高的健康范围，所以这份计划以维持体重为主，不再减少热量。"
            );
        };
    }
}
