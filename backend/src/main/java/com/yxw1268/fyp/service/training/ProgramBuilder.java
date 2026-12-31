package com.yxw1268.fyp.service.training;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Builds a week of training from a user's setup: which days train, what each session holds, and
 * how many sets, reps and seconds of rest each exercise gets. Everything here is a pure function of
 * its arguments; loads come from {@link Progression}.
 *
 * <p>A session is a list of slots, most important first: a movement pattern, the role the exercise
 * plays (main lift, secondary, accessory) and which of the suitable exercises to take, so that a
 * week's two upper-body sessions don't repeat each other. Slots are filled from the library in its
 * order of preference with what the user has and can do; when nothing suits, a related pattern
 * stands in, and failing that the slot is left out. Sessions longer than the user's time lose
 * their last accessories first.
 */
public final class ProgramBuilder {

    public static final String REST = "Rest";

    public enum Role {
        MAIN,
        SECONDARY,
        ACCESSORY,
    }

    /** One exercise of a session as planned, before loads. */
    public record Planned(Exercise exercise, Role role, int sets, int low, int high, int restSeconds) {
        /** For timed exercises low and high are seconds, otherwise reps. */
        public boolean timed() {
            return exercise.timed();
        }
    }

    record Slot(String pattern, Role role, int variant) {}

    private static Slot main(String pattern, int variant) {
        return new Slot(pattern, Role.MAIN, variant);
    }

    private static Slot second(String pattern, int variant) {
        return new Slot(pattern, Role.SECONDARY, variant);
    }

    private static Slot extra(String pattern, int variant) {
        return new Slot(pattern, Role.ACCESSORY, variant);
    }

    // Sessions, most important slot first. The sessions of one type alternate through the week.
    private static final Map<String, List<List<Slot>>> SESSIONS = Map.of(
        "FullBody",
        List.of(
            List.of(main("squat", 0), main("h_push", 0), second("h_pull", 0), second("glute", 0), extra("lateral_delt", 0), extra("core", 0)),
            List.of(main("hinge", 0), main("v_pull", 0), second("v_push", 0), second("lunge", 0), extra("triceps", 0), extra("core", 1)),
            List.of(main("squat", 1), second("h_push", 1), second("h_pull", 1), second("hamstring", 0), extra("biceps", 0), extra("calf", 0), extra("core", 2))
        ),
        "Upper",
        List.of(
            List.of(main("h_push", 0), main("h_pull", 0), second("v_push", 0), second("v_pull", 0), extra("lateral_delt", 0), extra("biceps", 0), extra("triceps", 0)),
            List.of(main("h_push", 1), main("v_pull", 0), second("h_pull", 1), second("v_push", 1), extra("rear_delt", 0), extra("triceps", 1), extra("biceps", 1))
        ),
        "Lower",
        List.of(
            List.of(main("squat", 0), second("hinge", 1), second("lunge", 0), extra("hamstring", 0), extra("calf", 0), extra("core", 0)),
            List.of(main("hinge", 0), second("squat", 1), second("glute", 0), extra("lunge", 1), extra("calf", 0), extra("core", 1))
        ),
        "Push",
        List.of(
            List.of(main("h_push", 0), second("v_push", 0), second("h_push", 1), extra("lateral_delt", 0), extra("triceps", 0), extra("core", 0)),
            List.of(main("v_push", 0), second("h_push", 1), second("h_push", 2), extra("lateral_delt", 1), extra("triceps", 1), extra("core", 1))
        ),
        "Pull",
        List.of(
            List.of(main("v_pull", 0), second("h_pull", 0), second("h_pull", 1), extra("rear_delt", 0), extra("biceps", 0), extra("biceps", 1)),
            List.of(main("h_pull", 0), second("v_pull", 1), second("h_pull", 2), extra("rear_delt", 1), extra("biceps", 1), extra("core", 2))
        ),
        "Legs",
        List.of(
            List.of(main("squat", 0), second("hinge", 1), second("lunge", 0), extra("hamstring", 0), extra("calf", 0), extra("core", 0)),
            List.of(main("hinge", 0), second("squat", 1), second("glute", 0), extra("lunge", 1), extra("calf", 0), extra("core", 1))
        )
    );

    /** What stands in for a pattern the user can't train, e.g. without a pull-up bar or with a sore knee. */
    private static final Map<String, List<String>> FALLBACKS = Map.ofEntries(
        Map.entry("squat", List.of("lunge", "glute", "hinge")),
        Map.entry("lunge", List.of("glute", "hamstring")),
        Map.entry("hinge", List.of("glute", "hamstring")),
        Map.entry("hamstring", List.of("hinge", "glute")),
        Map.entry("glute", List.of("hinge")),
        Map.entry("quad", List.of("squat")),
        Map.entry("v_pull", List.of("h_pull")),
        Map.entry("h_pull", List.of("rear_delt")),
        Map.entry("v_push", List.of("h_push")),
        Map.entry("h_push", List.of("triceps")),
        Map.entry("lateral_delt", List.of("rear_delt")),
        Map.entry("rear_delt", List.of("h_pull")),
        Map.entry("triceps", List.of()),
        Map.entry("biceps", List.of()),
        Map.entry("calf", List.of()),
        Map.entry("core", List.of())
    );

    // Index 0 = Sunday. Training days are spread so no more than two follow each other where possible.
    private static final Map<Integer, String[]> SCHEDULES = Map.of(
        2,
        new String[] { REST, "FullBody", REST, REST, "FullBody", REST, REST },
        3,
        new String[] { REST, "FullBody", REST, "FullBody", REST, "FullBody", REST },
        4,
        new String[] { REST, "Upper", "Lower", REST, "Upper", "Lower", REST },
        5,
        new String[] { REST, "Upper", "Lower", "Push", REST, "Pull", "Legs" },
        6,
        new String[] { REST, "Push", "Pull", "Legs", "Push", "Pull", "Legs" }
    );

    /** A warm-up before the first set, and a minute to move between exercises. */
    static final int WARM_UP_SECONDS = 5 * 60;
    static final int CHANGEOVER_SECONDS = 60;
    /** How long a set of repetitions takes to do, not counting the rest after it. */
    static final int SECONDS_PER_SET = 40;

    private ProgramBuilder() {}

    /** The week's session types by day, Sunday first, for this many training days. */
    public static String[] schedule(int days) {
        return SCHEDULES.get(Math.max(TrainingSetup.MIN_DAYS, Math.min(TrainingSetup.MAX_DAYS, days))).clone();
    }

    /** Whether a session type is one the builder knows. */
    public static boolean isSession(String type) {
        return SESSIONS.containsKey(type);
    }

    /**
     * Which of a week's sessions of its type a day holds: 0 for the first Upper of the week, 1 for
     * the second, and so on. The sessions of a type alternate, so this decides what the day holds.
     */
    public static int occurrence(String[] schedule, int day) {
        int n = 0;
        for (int d = 0; d < day; d++) {
            if (schedule[d].equals(schedule[day])) {
                n++;
            }
        }
        return n;
    }

    /**
     * The exercises of a session, with sets, reps and rest, cut to the user's time.
     *
     * @param type FullBody, Upper, Lower, Push, Pull or Legs
     * @param occurrence which of the week's sessions of this type it is
     * @param intensity 0..1 from the plan: how much volume the user can recover from this week
     */
    public static List<Planned> session(String type, int occurrence, TrainingSetup setup, double intensity) {
        List<List<Slot>> variants = SESSIONS.get(type);
        if (variants == null) {
            return List.of();
        }
        List<Slot> slots = variants.get(Math.floorMod(occurrence, variants.size()));
        List<Planned> planned = new ArrayList<>();
        Set<String> used = new HashSet<>();
        for (Slot slot : slots) {
            Exercise chosen = choose(slot, setup, used);
            if (chosen != null) {
                used.add(chosen.id());
                planned.add(plan(chosen, slot.role(), setup, intensity));
            }
        }
        return fitToTime(planned, setup.minutes());
    }

    /** The exercise for a slot: the user's own swap if it still suits, otherwise the library's pick. */
    static Exercise choose(Slot slot, TrainingSetup setup, Set<String> used) {
        List<String> patterns = new ArrayList<>();
        patterns.add(slot.pattern());
        patterns.addAll(FALLBACKS.getOrDefault(slot.pattern(), List.of()));
        for (String pattern : patterns) {
            List<Exercise> options = ExerciseLibrary.ofPattern(pattern)
                .stream()
                .filter(e -> e.level() <= setup.level() && setup.canDo(e) && !used.contains(e.id()))
                .toList();
            if (options.isEmpty()) {
                continue;
            }
            Exercise pick = options.get(Math.floorMod(slot.variant(), options.size()));
            return swapped(pick, setup, used);
        }
        return null;
    }

    /**
     * The exercise the user put in place of this one, if any and if they can still do it. A swap
     * may be above the user's level: they chose it, or earned it by mastering the easier one.
     */
    static Exercise swapped(Exercise pick, TrainingSetup setup, Set<String> used) {
        Exercise current = pick;
        // follow a chain of swaps (incline push-up -> push-up -> decline push-up), without looping
        for (int hops = 0; hops < 5; hops++) {
            String to = setup.swaps().get(current.id());
            Exercise next = to == null ? null : ExerciseLibrary.find(to).orElse(null);
            if (next == null || !setup.canDo(next) || used.contains(next.id()) || next.id().equals(pick.id())) {
                break;
            }
            current = next;
        }
        return current;
    }

    /** Sets, the rep (or seconds) range and rest for an exercise in a role. */
    public static Planned plan(Exercise e, Role role, TrainingSetup setup, double intensity) {
        int sets =
            switch (role) {
                case MAIN -> intensity >= 0.6 ? 4 : 3;
                case SECONDARY -> intensity <= 0.25 ? 2 : 3;
                case ACCESSORY -> intensity >= 0.6 ? 3 : 2;
            };
        int low;
        int high;
        if (e.timed()) {
            low = e.seconds() != null ? e.seconds().get(0) : 20;
            high = e.seconds() != null ? e.seconds().get(1) : 45;
        } else if (e.reps() != null) {
            low = e.reps().get(0);
            high = e.reps().get(1);
        } else if (e.weighted()) {
            int[] range =
                switch (role) {
                    case MAIN -> setup.level() == 1 ? new int[] { 8, 12 } : new int[] { 6, 10 };
                    case SECONDARY -> new int[] { 8, 12 };
                    case ACCESSORY -> new int[] { 10, 15 };
                };
            low = range[0];
            high = range[1];
        } else {
            low = role == Role.ACCESSORY ? 8 : 6;
            high = role == Role.ACCESSORY ? 20 : 15;
        }
        int rest;
        if (e.timed()) {
            rest = 45;
        } else if (e.weighted() && e.compound()) {
            rest = role == Role.MAIN ? 150 : 120;
        } else if (e.weighted()) {
            rest = 75;
        } else {
            rest = role == Role.ACCESSORY ? 60 : 75;
        }
        return new Planned(e, role, sets, low, high, rest);
    }

    /** Leave out accessories, then secondary lifts, then sets, until the session fits the time; never below two exercises. */
    static List<Planned> fitToTime(List<Planned> planned, int minutes) {
        List<Planned> fitted = new ArrayList<>(planned);
        int budget = minutes * 60;
        for (Role drop : new Role[] { Role.ACCESSORY, Role.SECONDARY }) {
            for (int i = fitted.size() - 1; i >= 0 && seconds(fitted) > budget && fitted.size() > 2; i--) {
                if (fitted.get(i).role() == drop) {
                    fitted.remove(i);
                }
            }
        }
        // still too long: take a set off the exercises with the most sets, keeping at least two each
        boolean changed = true;
        while (seconds(fitted) > budget && changed) {
            changed = false;
            int most = fitted.stream().mapToInt(Planned::sets).max().orElse(0);
            for (int i = fitted.size() - 1; i >= 0 && seconds(fitted) > budget; i--) {
                Planned p = fitted.get(i);
                if (p.sets() == most && p.sets() > 2) {
                    fitted.set(i, new Planned(p.exercise(), p.role(), p.sets() - 1, p.low(), p.high(), p.restSeconds()));
                    changed = true;
                }
            }
        }
        return List.copyOf(fitted);
    }

    /** About how long a session takes: warm-up, the sets with their rests, and moving between exercises. */
    public static int seconds(List<Planned> planned) {
        if (planned.isEmpty()) {
            return 0;
        }
        int total = WARM_UP_SECONDS;
        for (Planned p : planned) {
            int sides = p.exercise().perSide() ? 2 : 1;
            int work = (p.timed() ? p.high() : SECONDS_PER_SET) * sides;
            total += p.sets() * work + (p.sets() - 1) * p.restSeconds() + CHANGEOVER_SECONDS;
        }
        return total;
    }

    public static int minutes(List<Planned> planned) {
        return (int) Math.round(seconds(planned) / 60.0);
    }

    /**
     * Other exercises that train the same pattern and that the user has the equipment for, for a
     * swap: up to one level above theirs, since choosing a harder one is their call.
     */
    public static List<Exercise> alternatives(Exercise e, TrainingSetup setup) {
        int highest = Math.max(setup.level() + 1, e.level());
        return ExerciseLibrary.ofPattern(e.pattern()).stream().filter(o -> !o.id().equals(e.id()) && setup.canDo(o) && o.level() <= highest).toList();
    }
}
