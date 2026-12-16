package com.yxw1268.fyp.service.training;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;
import java.util.Map;

/**
 * One exercise of the library ({@code training/exercises.json}).
 *
 * @param pattern the movement it trains, e.g. squat, hinge, h_push; exercises of one pattern can replace each other
 * @param equipment everything it needs; empty for bodyweight
 * @param level 1 beginner, 2 intermediate, 3 advanced
 * @param load "weight" (sets of a load), "reps" (bodyweight or a band: repetitions only) or "time" (held for seconds)
 * @param perHand the load is per dumbbell
 * @param perSide reps (or seconds) are done on each side
 * @param joints joints it loads heavily, to leave it out when one of them hurts
 * @param start a first load for an untrained man, as a share of body weight (per dumbbell when perHand)
 * @param harder the next harder bodyweight exercise, once this one is easy
 * @param reps a rep range of its own, when the usual one for its role doesn't suit it
 * @param seconds the range of seconds to hold, for "time"
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record Exercise(
    String id,
    Map<String, String> name,
    String pattern,
    List<String> equipment,
    int level,
    String load,
    boolean compound,
    boolean perHand,
    boolean perSide,
    List<String> joints,
    Double start,
    String harder,
    List<Integer> reps,
    List<Integer> seconds,
    Map<String, String> cues
) {
    public static final String WEIGHT = "weight";
    public static final String REPS = "reps";
    public static final String TIME = "time";

    public Exercise {
        equipment = equipment == null ? List.of() : List.copyOf(equipment);
        joints = joints == null ? List.of() : List.copyOf(joints);
    }

    public boolean weighted() {
        return WEIGHT.equals(load);
    }

    public boolean timed() {
        return TIME.equals(load);
    }

    public String nameEn() {
        return name.get("en");
    }

    /** Lower-body exercises take heavier loads, and grow in bigger steps. */
    public boolean lowerBody() {
        return switch (pattern) {
            case "squat", "hinge", "lunge", "glute", "hamstring", "quad", "calf" -> true;
            default -> false;
        };
    }
}
