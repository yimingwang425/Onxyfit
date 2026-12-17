package com.yxw1268.fyp.service.training;

import java.util.Map;
import java.util.Set;

/**
 * What a user trains with and around, and what the first loads are estimated from.
 *
 * @param days training days a week, 2 to 6
 * @param minutes how long a session may take
 * @param equipment what they have, from {@link ExerciseLibrary#EQUIPMENT}; empty for bodyweight only
 * @param level 1 new to training, 2 trains regularly, 3 experienced
 * @param injuries joints that hurt, from {@link ExerciseLibrary#JOINTS}; exercises loading them are left out
 * @param swaps exercises the user replaced, by the id of the one replaced
 * @param lb whether loads are rounded to pounds rather than kilograms
 */
public record TrainingSetup(
    int days,
    int minutes,
    Set<String> equipment,
    int level,
    Set<String> injuries,
    Map<String, String> swaps,
    boolean male,
    double bodyWeightKg,
    int age,
    boolean lb
) {
    public static final int MIN_DAYS = 2;
    public static final int MAX_DAYS = 6;
    public static final int MIN_MINUTES = 15;
    public static final int MAX_MINUTES = 120;

    public TrainingSetup {
        days = Math.max(MIN_DAYS, Math.min(MAX_DAYS, days));
        minutes = Math.max(MIN_MINUTES, Math.min(MAX_MINUTES, minutes));
        level = Math.max(1, Math.min(3, level));
        equipment = equipment == null ? Set.of() : Set.copyOf(equipment);
        injuries = injuries == null ? Set.of() : Set.copyOf(injuries);
        swaps = swaps == null ? Map.of() : Map.copyOf(swaps);
    }

    public TrainingSetup withSwaps(Map<String, String> newSwaps) {
        return new TrainingSetup(days, minutes, equipment, level, injuries, newSwaps, male, bodyWeightKg, age, lb);
    }

    public TrainingSetup withMinutes(int newMinutes) {
        return new TrainingSetup(days, newMinutes, equipment, level, injuries, swaps, male, bodyWeightKg, age, lb);
    }

    /** For one day: shorter, with a joint spared and equipment that is taken left out. */
    public TrainingSetup forDay(DayOverride o) {
        if (o == null || o.isEmpty()) {
            return this;
        }
        Set<String> hurt = new java.util.HashSet<>(injuries);
        if (o.avoid() != null) {
            hurt.add(o.avoid());
        }
        Set<String> have = new java.util.HashSet<>(equipment);
        if (o.unavailable() != null) {
            o.unavailable().forEach(have::remove);
        }
        int time = o.minutes() == null ? minutes : Math.min(minutes, o.minutes());
        return new TrainingSetup(days, time, have, level, hurt, swaps, male, bodyWeightKg, age, lb);
    }

    /** Whether the user has what an exercise needs and none of the joints it loads hurt. */
    public boolean canDo(Exercise e) {
        return equipment.containsAll(e.equipment()) && e.joints().stream().noneMatch(injuries::contains);
    }
}
