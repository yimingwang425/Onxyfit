package com.yxw1268.fyp.domain.enumeration;

/**
 * The AI-made things a user can react to.
 */
public enum AiFeature {
    /** The week of meals generated for a plan. */
    MEAL_PLAN,
    /** A replacement meal the assistant proposed. */
    MEAL_SWAP,
    /** A change to this week's training the assistant proposed. */
    WEEK_CONSTRAINT,
    /** A change to food preferences the assistant proposed. */
    PREFERENCES,
}
