package com.yxw1268.fyp.service.plan;

import java.util.List;
import java.util.Map;

/**
 * The exercises of each session type, so the coach can say what a session holds.
 *
 * <p>The app builds the same sessions in {@code mobile/app/src/app/services/workout-plan.ts}
 * ({@code getRoutine}); the two must list the same exercises, and CoachIT checks that every name here
 * is also there. Sets grow with the plan's intensity exactly as in the app.
 */
public final class TrainingCatalog {

    public record Exercise(String name, int sets, String reps) {}

    private static final Exercise BENCH_PRESS = new Exercise("Bench Press", 4, "8-10");
    private static final Exercise PUSH_UPS = new Exercise("Push-ups", 3, "10-12");
    private static final Exercise OVERHEAD_PRESS = new Exercise("Overhead Press", 3, "8-10");
    private static final Exercise TRICEP_DIPS = new Exercise("Tricep Dips", 3, "10-12");
    private static final Exercise PULL_UPS = new Exercise("Pull-ups", 3, "6-8");
    private static final Exercise BARBELL_ROW = new Exercise("Barbell Row", 4, "8-10");
    private static final Exercise DUMBBELL_CURL = new Exercise("Dumbbell Bicep Curl", 3, "10-12");
    private static final Exercise SQUAT = new Exercise("Squat", 4, "8-10");
    private static final Exercise DEADLIFT = new Exercise("Deadlift", 3, "5-6");
    private static final Exercise LUNGES = new Exercise("Walking Lunges", 3, "12 each leg");
    private static final Exercise CALF_RAISES = new Exercise("Calf Raises", 3, "15-20");

    private static final Map<String, List<Exercise>> SESSIONS = Map.of(
        "Push",
        List.of(BENCH_PRESS, OVERHEAD_PRESS, PUSH_UPS, TRICEP_DIPS),
        "Pull",
        List.of(BARBELL_ROW, PULL_UPS, DUMBBELL_CURL),
        "Legs",
        List.of(SQUAT, DEADLIFT, LUNGES, CALF_RAISES),
        "Upper",
        List.of(BENCH_PRESS, BARBELL_ROW, OVERHEAD_PRESS, PULL_UPS),
        "Lower",
        List.of(SQUAT, DEADLIFT, LUNGES, CALF_RAISES),
        "FullBody",
        List.of(SQUAT, BENCH_PRESS, BARBELL_ROW, OVERHEAD_PRESS)
    );

    private TrainingCatalog() {}

    /** The main exercises of a session, with sets for this intensity (0..1); empty for rest or an unknown session. */
    public static List<Exercise> exercises(String session, double intensity) {
        int extra = (int) Math.round(Math.max(0, Math.min(1, intensity)) * 2);
        return SESSIONS.getOrDefault(session, List.of())
            .stream()
            .map(e -> new Exercise(e.name(), e.sets() + extra, e.reps()))
            .toList();
    }

    /** Every exercise name, for the check against the app. */
    public static List<String> allNames() {
        return SESSIONS.values().stream().flatMap(List::stream).map(Exercise::name).distinct().sorted().toList();
    }
}
