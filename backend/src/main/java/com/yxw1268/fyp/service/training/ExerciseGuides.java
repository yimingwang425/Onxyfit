package com.yxw1268.fyp.service.training;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * How to do each exercise well, in English and Chinese: how to set up, three cues in movement
 * order, the usual mistakes with their fix, where it should be felt, and the places people
 * feel it instead with the usual cause and fix. Read once from {@code training/guides.json}.
 *
 * <p>The text was drafted by a language model against fixed vocabularies (muscles, places,
 * settings), checked by a program and reviewed by hand. Nothing here is generated at run time.
 */
public final class ExerciseGuides {

    /** Muscles an exercise can target. */
    public static final Set<String> MUSCLES = Set.of(
        "quads", "glutes", "hamstrings", "adductors", "calves", "chest", "front_delts", "side_delts", "rear_delts",
        "lats", "upper_back", "traps", "biceps", "triceps", "forearms", "abs", "obliques", "lower_back"
    );
    /** Places a set can be felt instead of where it should be. */
    public static final Set<String> PLACES = Set.of(
        "lower_back", "knee", "shoulder_front", "neck", "wrist", "elbow", "hip_flexors", "front_delts", "traps",
        "biceps", "forearms", "quads", "hamstrings", "calves"
    );
    /** What a user can note about how they set up an exercise. */
    public static final Set<String> SETTINGS = Set.of(
        "seat", "back_pad", "leg_pad", "handles", "cable_height", "bench_angle", "foot_position", "grip", "stance",
        "rack_height", "safety_pins", "range_stop"
    );

    public record Mistake(String id, String en, String zh, Map<String, String> fix) {}

    public record WrongFeel(String where, Map<String, String> cause, Map<String, String> fix) {}

    /**
     * @param tempo seconds down, paused and up, or null for a hold
     * @param settings what is worth remembering between sessions, from {@link #SETTINGS}
     */
    public record Guide(
        Map<String, String> setup,
        Map<String, List<String>> steps,
        List<Mistake> mistakes,
        List<String> target,
        List<WrongFeel> wrongFeel,
        Map<String, String> breathing,
        List<Integer> tempo,
        List<String> settings
    ) {}

    private static final Map<String, Guide> ALL = load();

    private ExerciseGuides() {}

    public static Optional<Guide> of(String exerciseId) {
        return Optional.ofNullable(exerciseId == null ? null : ALL.get(exerciseId));
    }

    public static Map<String, Guide> all() {
        return ALL;
    }

    private static Map<String, Guide> load() {
        try (InputStream in = ExerciseGuides.class.getResourceAsStream("/training/guides.json")) {
            if (in == null) {
                throw new IllegalStateException("training/guides.json is missing");
            }
            return Map.copyOf(new ObjectMapper().readValue(in, new TypeReference<Map<String, Guide>>() {}));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
