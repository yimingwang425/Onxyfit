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
    /** A reply of the coach. */
    COACH_REPLY,
    /** A check-in the coach logged from what the user said. */
    CHECKIN,
    /** A note the coach kept, or forgot, about the user. */
    MEMORY,
    /** Food read from a photo or a description (in the log screen or by the coach). */
    FOOD_LOG,
    /** Adjusted portions for the rest of a day that went off plan. */
    PLAN_REPAIR,
    /** Today's session rebuilt for less time, a sore joint or taken equipment. */
    TRAINING_REPAIR,
}
