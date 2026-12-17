package com.yxw1268.fyp.service.training;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.ArrayList;
import java.util.List;

/**
 * How one day's session differs from the plan because of what happened that day: less time, a
 * joint that hurts, equipment that is taken. Stored with that day's check-in and gone the next day.
 * The session is rebuilt from the setup with these applied ({@link TrainingSetup#forDay}), so the
 * same rules that pick exercises for the plan pick today's replacements.
 *
 * @param minutes the time there is today, or null
 * @param avoid a joint to spare today, from {@link ExerciseLibrary#JOINTS}, or null
 * @param unavailable equipment that is taken or missing today, from {@link ExerciseLibrary#EQUIPMENT}
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record DayOverride(Integer minutes, String avoid, List<String> unavailable) {
    public static final int MIN_MINUTES = 10;

    public DayOverride {
        unavailable = unavailable == null ? List.of() : List.copyOf(unavailable);
    }

    public boolean isEmpty() {
        return minutes == null && avoid == null && unavailable.isEmpty();
    }

    /** This override with another request added: new values replace old ones, taken equipment adds up. */
    public DayOverride plus(DayOverride more) {
        if (more == null) {
            return this;
        }
        List<String> taken = new ArrayList<>(unavailable);
        more.unavailable().stream().filter(e -> !taken.contains(e)).forEach(taken::add);
        return new DayOverride(more.minutes() != null ? more.minutes() : minutes, more.avoid() != null ? more.avoid() : avoid, taken);
    }
}
