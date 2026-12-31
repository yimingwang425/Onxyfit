package com.yxw1268.fyp.service.training;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The exercises the training engine chooses from, in order of preference within each movement
 * pattern. Read once from {@code training/exercises.json}.
 */
public final class ExerciseLibrary {

    /** Everything a user can say they have. */
    public static final Set<String> EQUIPMENT = Set.of("barbell", "rack", "bench", "dumbbells", "kettlebell", "cable", "machine", "pullup_bar", "band");
    /** Joints a user can say hurt. */
    public static final Set<String> JOINTS = Set.of("knee", "lower_back", "shoulder", "wrist", "elbow");
    /** A commercial gym has all of it. */
    public static final Set<String> GYM = EQUIPMENT;

    private static final List<Exercise> ALL = load();
    private static final Map<String, Exercise> BY_ID = index(ALL);

    private ExerciseLibrary() {}

    public static List<Exercise> all() {
        return ALL;
    }

    public static Optional<Exercise> find(String id) {
        return Optional.ofNullable(id == null ? null : BY_ID.get(id));
    }

    public static Exercise get(String id) {
        return find(id).orElseThrow(() -> new IllegalArgumentException("No exercise " + id));
    }

    /** The exercises of a movement pattern, most preferred first. */
    public static List<Exercise> ofPattern(String pattern) {
        return ALL.stream().filter(e -> e.pattern().equals(pattern)).toList();
    }

    private static List<Exercise> load() {
        try (InputStream in = ExerciseLibrary.class.getResourceAsStream("/training/exercises.json")) {
            if (in == null) {
                throw new IllegalStateException("training/exercises.json is missing");
            }
            return List.copyOf(new ObjectMapper().readValue(in, new TypeReference<List<Exercise>>() {}));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Map<String, Exercise> index(List<Exercise> exercises) {
        Map<String, Exercise> byId = new LinkedHashMap<>();
        for (Exercise e : exercises) {
            if (byId.put(e.id(), e) != null) {
                throw new IllegalStateException("Duplicate exercise " + e.id());
            }
        }
        return Map.copyOf(byId);
    }
}
