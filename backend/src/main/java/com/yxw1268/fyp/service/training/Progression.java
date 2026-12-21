package com.yxw1268.fyp.service.training;

import com.yxw1268.fyp.service.training.ProgramBuilder.Planned;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * What to lift next time, from what was lifted before: double progression. Within an exercise's
 * rep range, add repetitions at the same load; once every set reaches the top of the range, add the
 * smallest real step of load (a pair of plates, the next dumbbell) and start again at the bottom.
 * Two sessions in a row that miss the bottom of the range take ten percent off. Bodyweight
 * exercises add reps up to the top of their range, then move to the next harder exercise; timed
 * ones add five seconds.
 *
 * <p>The last session the user logged is the truth: if they lifted something other than what was
 * suggested, the next suggestion starts from what they lifted. Pure functions throughout.
 */
public final class Progression {

    /** A set the user logged. Load in kilograms; reps or seconds as done. */
    public record LoggedSet(LocalDate date, int setIndex, Double weightKg, Integer reps, Integer seconds, boolean pain) {
        public LoggedSet(LocalDate date, int setIndex, Double weightKg, Integer reps, Integer seconds) {
            this(date, setIndex, weightKg, reps, seconds, false);
        }
    }

    /**
     * The suggestion for an exercise's working sets today.
     *
     * @param weightKg the load, for weighted exercises (per dumbbell when the exercise is per hand)
     * @param reps the reps to aim for in each set, for weighted and bodyweight exercises
     * @param seconds the seconds to hold, for timed exercises
     * @param reason why, as a code the app words in the user's language: see the constants below
     * @param previous the load and reps (or seconds) of the last session, for showing "last time"
     * @param levelUp an exercise to move on to next time, when this one has become easy
     */
    public record Target(Double weightKg, Integer reps, Integer seconds, String reason, Map<String, Object> params, String levelUp) {}

    // Reasons
    public static final String START = "start"; // first time, an estimated load: adjust it; the last set is a test set
    public static final String CALIBRATE = "calibrate"; // the first session's test set showed a better load
    public static final String START_REPS = "start_reps"; // first time, bodyweight or band
    public static final String INCREASE = "increase"; // every set at the top of the range: more load
    public static final String ADD_REPS = "add_reps"; // inside the range: one more rep
    public static final String REPEAT = "repeat"; // missed the bottom of the range once: same again
    public static final String DELOAD = "deload"; // missed it twice running: lighter, then build back
    public static final String HOLD = "hold"; // a recovery week: no load increase
    public static final String LEVEL_UP = "level_up"; // bodyweight exercise mastered: harder one next
    public static final String AT_TOP = "at_top"; // bodyweight exercise at its top with nothing harder
    public static final String ADD_TIME = "add_time"; // timed: five seconds more
    public static final String PAIN_HOLD = "pain_hold"; // a set hurt last time: nothing harder until it doesn't
    public static final String FUEL_HOLD = "fuel_hold"; // too little eaten lately: no heavier load today
    public static final String PRO_HOLD = "pro_hold"; // free plan: same as last time; raising it is the user's call

    static final double DELOAD_FACTOR = 0.9;
    static final int SECONDS_STEP = 5;
    /** Every set this many reps over the top of the range: the load was far too light. */
    static final int FAR_TOO_EASY = 3;
    /** Reps left in reserve on the first session's test set, and at the bottom of the range after it. */
    static final int RESERVE = 2;

    private Progression() {}

    /**
     * @param history sets logged for this exercise on earlier days, any order
     * @param recoveryWeek the plan asks for a lighter week: loads are not raised
     */
    public static Target next(Planned planned, List<LoggedSet> history, TrainingSetup setup, boolean recoveryWeek) {
        return next(planned, history, setup, recoveryWeek, false);
    }

    /**
     * As above, also holding back what the rest of the user's life says to hold back.
     *
     * <p>A set that hurt last session (the user said so) means nothing gets harder: same load,
     * same reps, until a session goes by without pain. Too little food lately ({@code underFed})
     * means no heavier load or harder variation today; adding a rep is still fine. Neither ever
     * lowers a suggestion: they only stop it going up.
     */
    public static Target next(Planned planned, List<LoggedSet> history, TrainingSetup setup, boolean recoveryWeek, boolean underFed) {
        return next(planned, history, setup, recoveryWeek, underFed, true);
    }

    /**
     * As above. Without {@code autoProgress} (the free plan) a step up (more load, a rep, five
     * seconds or a harder variation) becomes last session again, marked {@link #PRO_HOLD}: the
     * user raises it by logging more. Corrections still apply: the first session's calibration,
     * deloads after misses, and every hold above.
     */
    public static Target next(
        Planned planned,
        List<LoggedSet> history,
        TrainingSetup setup,
        boolean recoveryWeek,
        boolean underFed,
        boolean autoProgress
    ) {
        Target target = adjusted(planned, history, setup, recoveryWeek, underFed);
        if (autoProgress || !STEPS_UP.contains(target.reason())) {
            return target;
        }
        List<List<LoggedSet>> sessions = sessionsNewestFirst(history);
        if (sessions.isEmpty() || !harder(target, sessions.get(0))) {
            return target;
        }
        return repeatOf(planned, sessions.get(0), PRO_HOLD);
    }

    private static final java.util.Set<String> STEPS_UP = java.util.Set.of(INCREASE, ADD_REPS, LEVEL_UP, ADD_TIME);

    private static Target adjusted(Planned planned, List<LoggedSet> history, TrainingSetup setup, boolean recoveryWeek, boolean underFed) {
        Target target = base(planned, history, setup, recoveryWeek);
        List<List<LoggedSet>> sessions = sessionsNewestFirst(history);
        if (sessions.isEmpty()) {
            return target;
        }
        List<LoggedSet> last = sessions.get(0);
        if (last.stream().anyMatch(LoggedSet::pain) && harder(target, last)) {
            return repeatOf(planned, last, PAIN_HOLD);
        }
        if (underFed && heavier(target, last)) {
            return repeatOf(planned, last, FUEL_HOLD);
        }
        return target;
    }

    /** Whether a suggestion asks for more than the last session did: load, reps, seconds or a harder variation. */
    private static boolean harder(Target t, List<LoggedSet> last) {
        if (heavier(t, last)) {
            return true;
        }
        if (t.reps() != null && t.reps() > last.stream().filter(s -> s.reps() != null).mapToInt(LoggedSet::reps).min().orElse(Integer.MAX_VALUE)) {
            return true;
        }
        return t.seconds() != null && t.seconds() > last.stream().filter(s -> s.seconds() != null).mapToInt(LoggedSet::seconds).min().orElse(Integer.MAX_VALUE);
    }

    /** Whether a suggestion asks for a heavier load or a harder variation than the last session. */
    private static boolean heavier(Target t, List<LoggedSet> last) {
        if (t.levelUp() != null || LEVEL_UP.equals(t.reason())) {
            return true;
        }
        List<LoggedSet> w = working(last);
        return t.weightKg() != null && !w.isEmpty() && t.weightKg() > topLoad(w) + 0.01;
    }

    /** The last session again: its top load and the fewest reps (or seconds) done, within the planned range. */
    private static Target repeatOf(Planned p, List<LoggedSet> last, String reason) {
        List<LoggedSet> w = working(last);
        if (!w.isEmpty()) {
            double load = topLoad(w);
            List<Integer> reps = repsAt(w, load);
            int fewest = reps.stream().mapToInt(Integer::intValue).min().orElse(p.low());
            return new Target(load, Math.max(p.low(), Math.min(p.high(), fewest)), null, reason, previous(load, reps), null);
        }
        List<Integer> secs = last.stream().filter(s -> s.seconds() != null).map(LoggedSet::seconds).toList();
        if (!secs.isEmpty()) {
            int fewest = secs.stream().mapToInt(Integer::intValue).min().orElseThrow();
            Map<String, Object> prev = new LinkedHashMap<>();
            prev.put("seconds", secs);
            return new Target(null, null, fewest, reason, prev, null);
        }
        List<Integer> reps = last.stream().filter(s -> s.reps() != null).map(LoggedSet::reps).toList();
        int fewest = reps.stream().mapToInt(Integer::intValue).min().orElse(p.low());
        return new Target(null, Math.max(p.low(), Math.min(p.high(), fewest)), null, reason, previous(null, reps), null);
    }

    private static Target base(Planned planned, List<LoggedSet> history, TrainingSetup setup, boolean recoveryWeek) {
        Exercise e = planned.exercise();
        List<List<LoggedSet>> sessions = sessionsNewestFirst(history);
        if (e.timed()) {
            return nextTime(planned, sessions);
        }
        if (!e.weighted()) {
            return nextReps(planned, sessions);
        }
        return nextWeight(planned, sessions, setup, recoveryWeek);
    }

    private static Target nextWeight(Planned p, List<List<LoggedSet>> sessions, TrainingSetup setup, boolean recoveryWeek) {
        Exercise e = p.exercise();
        Implement implement = Implement.of(e);
        List<LoggedSet> last = sessions.isEmpty() ? List.of() : working(sessions.get(0));
        if (last.isEmpty()) {
            double start = implement.roundDown(startingLoadKg(e, setup), setup.lb());
            return new Target(start, p.low(), null, START, Map.of(), null);
        }
        double load = topLoad(last);
        List<Integer> reps = repsAt(last, load);
        Map<String, Object> previous = previous(load, reps);
        int lowestReps = reps.stream().mapToInt(Integer::intValue).min().orElse(0);
        if (sessions.size() == 1) {
            // The first session asks for the last set to stop two reps short of failure. Its reps
            // say how far the estimate was off: move straight to the load that leaves two in
            // reserve at the bottom of the range, rather than creeping there a step at a time.
            int best = reps.stream().mapToInt(Integer::intValue).max().orElse(0);
            double calibrated = implement.roundDown(load * (30.0 + best + RESERVE) / (30.0 + p.low() + RESERVE), setup.lb());
            boolean muchLighter = lowestReps < p.low() && calibrated < load;
            boolean muchHeavier = !recoveryWeek && calibrated >= implement.stepUp(load, e.lowerBody(), setup.lb());
            if (muchLighter || muchHeavier) {
                return new Target(calibrated, p.low(), null, CALIBRATE, with(previous, "from", load), null);
            }
        }
        boolean allAtTop = reps.size() >= p.sets() && lowestReps >= p.high();
        boolean allInRange = lowestReps >= p.low();

        if (allAtTop && !recoveryWeek) {
            double next = implement.stepUp(load, e.lowerBody(), setup.lb());
            int repsAtNext = (int) Math.floor(30 * (e1rm(load, lowestReps) / next - 1));
            if (repsAtNext < p.low() - 1 && lowestReps < p.high() + FAR_TOO_EASY) {
                // The next real load is a big jump (light dumbbells go up 10-15% at a time) and
                // would land well below the range: earn it with a few reps over the top first.
                return new Target(load, lowestReps + 1, null, ADD_REPS, with(previous, "next", next), null);
            }
            if (lowestReps >= p.high() + FAR_TOO_EASY) {
                // far too light, as a first estimate can be: go straight to about the right load
                double estimate = implement.roundDown(e1rm(load, lowestReps) / (1 + p.low() / 30.0), setup.lb());
                next = Math.max(next, estimate);
            }
            return new Target(next, p.low(), null, INCREASE, with(previous, "from", load), null);
        }
        if (allAtTop) {
            return new Target(load, p.high(), null, HOLD, previous, null);
        }
        if (allInRange) {
            return new Target(load, Math.min(p.high(), lowestReps + 1), null, ADD_REPS, previous, null);
        }
        boolean missedBefore =
            sessions.size() > 1 &&
            !working(sessions.get(1)).isEmpty() &&
            topLoad(working(sessions.get(1))) >= load &&
            repsAt(working(sessions.get(1)), topLoad(working(sessions.get(1)))).stream().anyMatch(r -> r < p.low());
        if (missedBefore) {
            double lighter = implement.roundDown(load * DELOAD_FACTOR, setup.lb());
            if (lighter >= load) {
                lighter = implement.stepDown(load, setup.lb());
            }
            return new Target(lighter, p.low(), null, DELOAD, with(previous, "from", load), null);
        }
        return new Target(load, p.low(), null, REPEAT, previous, null);
    }

    private static Target nextReps(Planned p, List<List<LoggedSet>> sessions) {
        Exercise e = p.exercise();
        List<LoggedSet> last = sessions.isEmpty() ? List.of() : sessions.get(0).stream().filter(s -> s.reps() != null && s.reps() > 0).toList();
        if (last.isEmpty()) {
            return new Target(null, p.low(), null, START_REPS, Map.of(), null);
        }
        List<Integer> reps = last.stream().sorted(Comparator.comparingInt(LoggedSet::setIndex)).map(LoggedSet::reps).toList();
        Map<String, Object> previous = previous(null, reps);
        int lowest = reps.stream().mapToInt(Integer::intValue).min().orElse(0);
        if (reps.size() >= p.sets() && lowest >= p.high()) {
            if (e.harder() != null) {
                return new Target(null, p.high(), null, LEVEL_UP, with(previous, "next", e.harder()), e.harder());
            }
            return new Target(null, p.high(), null, AT_TOP, previous, null);
        }
        return new Target(null, Math.max(p.low(), Math.min(p.high(), lowest + 1)), null, ADD_REPS, previous, null);
    }

    private static Target nextTime(Planned p, List<List<LoggedSet>> sessions) {
        List<LoggedSet> last = sessions.isEmpty() ? List.of() : sessions.get(0).stream().filter(s -> s.seconds() != null && s.seconds() > 0).toList();
        if (last.isEmpty()) {
            return new Target(null, null, p.low(), START_REPS, Map.of(), null);
        }
        int shortest = last.stream().mapToInt(LoggedSet::seconds).min().orElse(0);
        int next = Math.max(p.low(), Math.min(p.high(), shortest + SECONDS_STEP));
        Map<String, Object> previous = new LinkedHashMap<>();
        previous.put("seconds", last.stream().sorted(Comparator.comparingInt(LoggedSet::setIndex)).map(LoggedSet::seconds).toList());
        return new Target(null, null, next, next > shortest ? ADD_TIME : AT_TOP, previous, null);
    }

    // ------------------------------------------------------------------ starting loads

    /**
     * A conservative first load: a share of body weight for an untrained man, scaled for women,
     * experience and age. It only has to be in the right range; whatever the user actually lifts
     * becomes the starting point.
     */
    public static double startingLoadKg(Exercise e, TrainingSetup setup) {
        double share = e.start() == null ? 0 : e.start();
        double body = Math.min(Math.max(setup.bodyWeightKg(), 40), 100);
        double sex = setup.male() ? 1.0 : e.lowerBody() ? 0.75 : 0.6;
        double experience =
            switch (setup.level()) {
                case 3 -> 1.8;
                case 2 -> 1.4;
                default -> 1.0;
            };
        double age = setup.age() >= 60 ? 0.75 : setup.age() >= 50 ? 0.85 : 1.0;
        return share * body * sex * experience * age;
    }

    /** The smallest real change of load for an exercise, in the user's unit (kg or lb), for the app's steppers. */
    public static double step(Exercise e, boolean lb) {
        Implement implement = Implement.of(e);
        return lb ? implement.stepLb : implement.stepKg;
    }

    /** Estimated one-repetition maximum (Epley), to compare sessions with different loads and reps. */
    public static double e1rm(double weightKg, int reps) {
        return reps <= 1 ? weightKg : weightKg * (1 + reps / 30.0);
    }

    // ------------------------------------------------------------------ helpers

    static List<List<LoggedSet>> sessionsNewestFirst(List<LoggedSet> history) {
        TreeMap<LocalDate, List<LoggedSet>> byDate = new TreeMap<>(Comparator.reverseOrder());
        for (LoggedSet s : history) {
            byDate.computeIfAbsent(s.date(), d -> new ArrayList<>()).add(s);
        }
        return new ArrayList<>(byDate.values());
    }

    /** The sets of a session with a load and reps. */
    private static List<LoggedSet> working(List<LoggedSet> session) {
        return session.stream().filter(s -> s.weightKg() != null && s.weightKg() > 0 && s.reps() != null && s.reps() > 0).toList();
    }

    private static double topLoad(List<LoggedSet> sets) {
        return sets.stream().mapToDouble(LoggedSet::weightKg).max().orElse(0);
    }

    /** Reps of the sets done at a load, in set order. */
    private static List<Integer> repsAt(List<LoggedSet> sets, double load) {
        return sets.stream().filter(s -> Math.abs(s.weightKg() - load) < 0.01).sorted(Comparator.comparingInt(LoggedSet::setIndex)).map(LoggedSet::reps).toList();
    }

    private static Map<String, Object> previous(Double load, List<Integer> reps) {
        Map<String, Object> m = new LinkedHashMap<>();
        if (load != null) {
            m.put("weightKg", load);
        }
        m.put("reps", reps);
        return m;
    }

    private static Map<String, Object> with(Map<String, Object> m, String key, Object value) {
        Map<String, Object> copy = new LinkedHashMap<>(m);
        copy.put(key, value);
        return copy;
    }

    /** One warm-up set: done before the work sets, never logged or used for progression. */
    public record Warmup(double weightKg, int reps) {}

    // share of the work load, reps: enough to rehearse the movement without tiring it
    private static final double[][] RAMP = { { 0.5, 8 }, { 0.7, 5 }, { 0.85, 2 } };
    private static final int EMPTY_BAR_REPS = 10;

    /**
     * Warm-up sets for a compound lift's work load, on the real plate grid: the empty bar first for
     * a barbell, then about 50%, 70% and 85%, each lighter than the next and than the work load.
     * Fewer than two is not worth a ramp: the lift is light enough to start on.
     */
    public static List<Warmup> warmups(Exercise e, Double workKg, boolean lb) {
        if (!e.weighted() || !e.compound() || workKg == null) {
            return List.of();
        }
        Implement implement = Implement.of(e);
        List<Warmup> ramp = new ArrayList<>();
        if (implement == Implement.BARBELL) {
            ramp.add(new Warmup(implement.roundDown(0, lb), EMPTY_BAR_REPS));
        }
        for (double[] r : RAMP) {
            double kg = implement.roundDown(workKg * r[0], lb);
            double last = ramp.isEmpty() ? 0 : ramp.get(ramp.size() - 1).weightKg();
            if (kg > last + 1e-6 && kg < workKg - 1e-6) {
                ramp.add(new Warmup(kg, (int) r[1]));
            }
        }
        if (!ramp.isEmpty() && ramp.get(0).weightKg() >= workKg - 1e-6) {
            ramp.remove(0);
        }
        return ramp.size() < 2 ? List.of() : List.copyOf(ramp);
    }

    /** What a load is made of decides its smallest step and lightest weight. */
    enum Implement {
        // kilograms: step, lightest; pounds: step, lightest
        BARBELL(2.5, 20, 5, 45),
        DUMBBELL(2, 2, 5, 5),
        KETTLEBELL(4, 8, 5, 15),
        CABLE(2.5, 5, 5, 10),
        MACHINE(5, 10, 10, 20);

        private static final double LB = 0.45359237;

        final double stepKg;
        final double minKg;
        final double stepLb;
        final double minLb;

        Implement(double stepKg, double minKg, double stepLb, double minLb) {
            this.stepKg = stepKg;
            this.minKg = minKg;
            this.stepLb = stepLb;
            this.minLb = minLb;
        }

        static Implement of(Exercise e) {
            List<String> eq = e.equipment();
            if (eq.contains("barbell")) return BARBELL;
            if (eq.contains("dumbbells")) return DUMBBELL;
            if (eq.contains("kettlebell")) return KETTLEBELL;
            if (eq.contains("cable")) return CABLE;
            return MACHINE;
        }

        /** The heaviest real load at or below this one, never below the lightest. */
        double roundDown(double kg, boolean lb) {
            if (lb) {
                double pounds = Math.max(minLb, Math.floor(kg / LB / stepLb + 1e-9) * stepLb);
                return round3(pounds * LB);
            }
            return round3(Math.max(minKg, Math.floor(kg / stepKg + 1e-9) * stepKg));
        }

        /**
         * The next real load above this one: one step (two for a barbell lower-body lift, which
         * grows faster), from the grid, so an odd load a user entered lands back on it.
         */
        double stepUp(double kg, boolean lowerBody, boolean lb) {
            int steps = this == BARBELL && lowerBody ? 2 : 1;
            if (lb) {
                double pounds = kg / LB;
                double next = Math.floor(pounds / stepLb + 1e-6) * stepLb + steps * stepLb;
                return round3(Math.max(minLb, next) * LB);
            }
            double next = Math.floor(kg / stepKg + 1e-6) * stepKg + steps * stepKg;
            return round3(Math.max(minKg, next));
        }

        double stepDown(double kg, boolean lb) {
            if (lb) {
                return round3(Math.max(minLb, Math.ceil(kg / LB / stepLb - 1e-6) * stepLb - stepLb) * LB);
            }
            return round3(Math.max(minKg, Math.ceil(kg / stepKg - 1e-6) * stepKg - stepKg));
        }

        private static double round3(double v) {
            return Math.round(v * 1000) / 1000.0;
        }
    }
}
