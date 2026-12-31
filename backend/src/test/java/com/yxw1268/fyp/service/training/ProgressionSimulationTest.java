package com.yxw1268.fyp.service.training;

import static org.assertj.core.api.Assertions.assertThat;

import com.yxw1268.fyp.service.training.ProgramBuilder.Planned;
import com.yxw1268.fyp.service.training.ProgramBuilder.Role;
import com.yxw1268.fyp.service.training.Progression.LoggedSet;
import com.yxw1268.fyp.service.training.Progression.Target;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Simulated lifters following the real {@link Progression} for 16 weeks, three sessions a week.
 *
 * <p>Each lifter has a true one-rep maximum that the engine doesn't know, anywhere from 0.6 to 1.8
 * times what the starting estimate assumes. It grows about 1% a week (a beginner's pace, halving
 * after two months), varies ±4% from day to day, and every set after the first costs half a rep of
 * fatigue. A set's reps follow from the load by the Epley relation. Lifters do the reps they are
 * asked for, or as many as they can when that is fewer; they never do more, except on the first
 * session's last set, which the app asks them to take to two reps short of failure.
 *
 * <p>Two kinds of lifter. "Adjusts the start" does what the first session asks: picks a load they
 * could do two or three more reps with (their own judgement, off by up to ±15%). "Takes the start
 * as given" lifts the estimate whatever it is, the worst case for a bad estimate.
 *
 * <p>What is measured, after the first session:
 * <ul>
 *   <li>missed: share of sessions with a set below the bottom of the rep range (too heavy);</li>
 *   <li>load vs capacity: the suggested load over the heaviest load the lifter could do for the
 *       bottom of the range that day, in the last four weeks (1.0 = right at the limit; double
 *       progression should sit somewhat below it, never above);</li>
 *   <li>after a setback: sessions with a miss once true strength drops 12% for two weeks.</li>
 * </ul>
 * Simulated people under stated assumptions, not evidence about real users.
 */
class ProgressionSimulationTest {

    private static final int LIFTERS = 400;
    private static final int SESSIONS = 48;
    private static final LocalDate START = LocalDate.parse("2026-01-05");

    record Result(double missed, double loadVsCapacity, double setbackMisses, double sessionsToNinetyPercent) {}

    @Test
    void doubleProgressionTracksWhatEachLifterCanDo() {
        TrainingSetup setup = new TrainingSetup(3, 60, ExerciseLibrary.GYM, 1, Set.of(), Map.of(), true, 75, 30, false);
        List<String> exercises = List.of("bench_press", "back_squat", "db_bench_press", "lat_pulldown", "goblet_squat");
        StringBuilder table = new StringBuilder(
            String.format(Locale.ROOT, "%n%-16s %-14s %8s %10s %10s %10s%n", "exercise", "lifter", "missed", "load/cap", "setback", "to 90%")
        );
        Map<String, Result[]> results = new java.util.LinkedHashMap<>();
        for (String id : exercises) {
            Planned planned = ProgramBuilder.plan(ExerciseLibrary.get(id), Role.MAIN, setup, 0.5);
            Result[] r = { simulate(planned, setup, true, false, 1), simulate(planned, setup, false, false, 2), simulate(planned, setup, true, true, 3) };
            results.put(id, r);
            table.append(row(id, "adjusts start", r[0], r[2]));
            table.append(row(id, "takes start", r[1], null));
        }
        System.out.println(table);
        for (var entry : results.entrySet()) {
            String id = entry.getKey();
            Result adjusts = entry.getValue()[0];
            Result literal = entry.getValue()[1];
            Result setback = entry.getValue()[2];

            assertThat(adjusts.missed()).as(id + " missed").isLessThan(0.15);
            assertThat(adjusts.loadVsCapacity()).as(id + " load vs capacity").isBetween(0.80, 1.0);
            assertThat(setback.setbackMisses()).as(id + " misses after a setback").isLessThan(3.0);
            // even taking a poor estimate as given, the lifter is close to their capacity within weeks, not months
            assertThat(literal.sessionsToNinetyPercent()).as(id + " sessions to 90%").isLessThan(4);
            assertThat(literal.missed()).as(id + " missed, start as given").isLessThan(0.2);
        }
    }

    @Test
    void aRecoveryWeekNeverRaisesTheLoad() {
        TrainingSetup setup = new TrainingSetup(3, 60, ExerciseLibrary.GYM, 2, Set.of(), Map.of(), true, 75, 30, false);
        Planned planned = ProgramBuilder.plan(ExerciseLibrary.get("bench_press"), Role.MAIN, setup, 0.5);
        List<LoggedSet> allAtTop = atTop(planned, 60.0);
        assertThat(Progression.next(planned, allAtTop, setup, false).weightKg()).isGreaterThan(60.0);
        Target hold = Progression.next(planned, allAtTop, setup, true);
        assertThat(hold.weightKg()).isEqualTo(60.0);
        assertThat(hold.reason()).isEqualTo(Progression.HOLD);
    }

    @Test
    void loadsAreRealPlatesAndDumbbellsInKilogramsOrPounds() {
        TrainingSetup kg = new TrainingSetup(3, 60, ExerciseLibrary.GYM, 2, Set.of(), Map.of(), true, 75, 30, false);
        TrainingSetup lb = new TrainingSetup(3, 60, ExerciseLibrary.GYM, 2, Set.of(), Map.of(), true, 75, 30, true);
        Planned bench = ProgramBuilder.plan(ExerciseLibrary.get("bench_press"), Role.MAIN, kg, 0.5);
        Planned squat = ProgramBuilder.plan(ExerciseLibrary.get("back_squat"), Role.MAIN, kg, 0.5);
        Planned dumbbell = ProgramBuilder.plan(ExerciseLibrary.get("db_bench_press"), Role.MAIN, kg, 0.5);

        assertThat(Progression.next(bench, atTop(bench, 60.0), kg, false).weightKg()).isEqualTo(62.5);
        assertThat(Progression.next(squat, atTop(squat, 60.0), kg, false).weightKg()).isEqualTo(65.0);
        assertThat(Progression.next(dumbbell, atTop(dumbbell, 24.0), kg, false).weightKg()).isEqualTo(26.0);
        // light dumbbells jump 14%: earn it with a rep over the top first
        Target earn = Progression.next(dumbbell, atTop(dumbbell, 14.0), kg, false);
        assertThat(earn.weightKg()).isEqualTo(14.0);
        assertThat(earn.reps()).isEqualTo(dumbbell.high() + 1);
        assertThat(earn.params()).containsEntry("next", 16.0);
        // an odd load the user typed lands back on the grid
        assertThat(Progression.next(dumbbell, atTop(dumbbell, 12.5), kg, false).weightKg()).isEqualTo(14.0);
        // pounds: 135 lb on the bench goes to 140 lb
        double next = Progression.next(bench, atTop(bench, 135 * 0.45359237), lb, false).weightKg();
        assertThat(next / 0.45359237).isCloseTo(140.0, org.assertj.core.data.Offset.offset(0.01));
        // a first estimate is a real load too, never lighter than the empty bar
        Target first = Progression.next(bench, List.of(), kg, false);
        assertThat(first.reason()).isEqualTo(Progression.START);
        assertThat(first.weightKg() % 2.5).isZero();
        assertThat(first.weightKg()).isGreaterThanOrEqualTo(20.0);
    }

    @Test
    void aMasteredBodyweightExerciseLeadsToTheHarderOne() {
        TrainingSetup home = new TrainingSetup(3, 60, Set.of(), 1, Set.of(), Map.of(), true, 75, 30, false);
        Planned planned = ProgramBuilder.plan(ExerciseLibrary.get("incline_push_up"), Role.MAIN, home, 0.5);
        List<LoggedSet> sets = new ArrayList<>();
        for (int i = 0; i < planned.sets(); i++) sets.add(new LoggedSet(START, i, null, planned.high(), null));
        Target t = Progression.next(planned, sets, home, false);
        assertThat(t.reason()).isEqualTo(Progression.LEVEL_UP);
        assertThat(t.levelUp()).isEqualTo("push_up");
    }

    @Test
    void aSetThatHurtHoldsEverythingAndTooLittleFoodHoldsOnlyTheLoad() {
        TrainingSetup setup = new TrainingSetup(3, 60, ExerciseLibrary.GYM, 2, Set.of(), Map.of(), true, 75, 30, false);
        Planned bench = ProgramBuilder.plan(ExerciseLibrary.get("bench_press"), Role.MAIN, setup, 0.5);

        // at the top of the range, but the last set hurt: same load, same reps
        List<LoggedSet> hurt = new ArrayList<>(atTop(bench, 60.0));
        LoggedSet last = hurt.remove(hurt.size() - 1);
        hurt.add(new LoggedSet(last.date(), last.setIndex(), last.weightKg(), last.reps(), null, true));
        Target held = Progression.next(bench, hurt, setup, false, false);
        assertThat(held.reason()).isEqualTo(Progression.PAIN_HOLD);
        assertThat(held.weightKg()).isEqualTo(60.0);
        assertThat(held.reps()).isEqualTo(bench.high());

        // inside the range with pain: no extra rep either
        List<LoggedSet> midHurt = new ArrayList<>();
        for (int i = 0; i < bench.sets(); i++) midHurt.add(new LoggedSet(START, i, 60.0, bench.low(), null, i == 0));
        midHurt.addAll(0, atTop(bench, 55.0).subList(0, bench.sets()));
        Target noRep = Progression.next(bench, midHurt, setup, false, false);
        assertThat(noRep.reason()).isEqualTo(Progression.PAIN_HOLD);
        assertThat(noRep.reps()).isEqualTo(bench.low());

        // a session without pain afterwards lets it move again
        assertThat(Progression.next(bench, atTop(bench, 60.0), setup, false, false).weightKg()).isGreaterThan(60.0);

        // under-fed: no heavier load...
        Target fuel = Progression.next(bench, atTop(bench, 60.0), setup, false, true);
        assertThat(fuel.reason()).isEqualTo(Progression.FUEL_HOLD);
        assertThat(fuel.weightKg()).isEqualTo(60.0);
        // ...but one more rep inside the range is fine, and a lighter suggestion is never held up
        List<LoggedSet> inRange = new ArrayList<>(atTop(bench, 55.0).subList(0, bench.sets()));
        for (int i = 0; i < bench.sets(); i++) inRange.add(new LoggedSet(START, i, 60.0, bench.low(), null));
        assertThat(Progression.next(bench, inRange, setup, false, true).reason()).isEqualTo(Progression.ADD_REPS);
        List<LoggedSet> missed = new ArrayList<>();
        for (int i = 0; i < bench.sets(); i++) missed.add(new LoggedSet(START.minusDays(3), i, 60.0, bench.low() - 2, null));
        for (int i = 0; i < bench.sets(); i++) missed.add(new LoggedSet(START, i, 60.0, bench.low() - 2, null));
        assertThat(Progression.next(bench, missed, setup, false, true).reason()).isEqualTo(Progression.DELOAD);

        // a bodyweight exercise is not moved on to its harder version while under-fed
        TrainingSetup home = new TrainingSetup(3, 60, Set.of(), 1, Set.of(), Map.of(), true, 75, 30, false);
        Planned incline = ProgramBuilder.plan(ExerciseLibrary.get("incline_push_up"), Role.MAIN, home, 0.5);
        List<LoggedSet> mastered = new ArrayList<>();
        for (int i = 0; i < incline.sets(); i++) mastered.add(new LoggedSet(START, i, null, incline.high(), null));
        Target stay = Progression.next(incline, mastered, home, false, true);
        assertThat(stay.reason()).isEqualTo(Progression.FUEL_HOLD);
        assertThat(stay.levelUp()).isNull();
    }

    @Test
    void theFreePlanRepeatsLastSessionButStillCorrects() {
        TrainingSetup setup = new TrainingSetup(3, 60, ExerciseLibrary.GYM, 2, Set.of(), Map.of(), true, 75, 30, false);
        Planned bench = ProgramBuilder.plan(ExerciseLibrary.get("bench_press"), Role.MAIN, setup, 0.5);

        // every set at the top: Pro adds weight, the free plan repeats the session
        assertThat(Progression.next(bench, atTop(bench, 60.0), setup, false, false, true).reason()).isEqualTo(Progression.INCREASE);
        Target same = Progression.next(bench, atTop(bench, 60.0), setup, false, false, false);
        assertThat(same.reason()).isEqualTo(Progression.PRO_HOLD);
        assertThat(same.weightKg()).isEqualTo(60.0);
        assertThat(same.reps()).isEqualTo(bench.high());

        // the user raising it themselves carries on from what they logged
        assertThat(Progression.next(bench, atTop(bench, 62.5), setup, false, false, false).weightKg()).isEqualTo(62.5);

        // missing twice still deloads: corrections are not a Pro feature
        List<LoggedSet> missed = new ArrayList<>();
        for (int i = 0; i < bench.sets(); i++) missed.add(new LoggedSet(START.minusDays(3), i, 60.0, bench.low() - 2, null));
        for (int i = 0; i < bench.sets(); i++) missed.add(new LoggedSet(START, i, 60.0, bench.low() - 2, null));
        assertThat(Progression.next(bench, missed, setup, false, false, false).reason()).isEqualTo(Progression.DELOAD);

        // a mastered bodyweight exercise is not moved on to its harder version
        TrainingSetup home = new TrainingSetup(3, 60, Set.of(), 1, Set.of(), Map.of(), true, 75, 30, false);
        Planned incline = ProgramBuilder.plan(ExerciseLibrary.get("incline_push_up"), Role.MAIN, home, 0.5);
        List<LoggedSet> mastered = new ArrayList<>();
        for (int i = 0; i < incline.sets(); i++) mastered.add(new LoggedSet(START, i, null, incline.high(), null));
        Target stay = Progression.next(incline, mastered, home, false, false, false);
        assertThat(stay.reason()).isEqualTo(Progression.PRO_HOLD);
        assertThat(stay.levelUp()).isNull();
    }

    /** A session with every set at the top of the range, after an earlier one (so not the first). */
    private static List<LoggedSet> atTop(Planned p, double load) {
        List<LoggedSet> sets = new ArrayList<>();
        for (int i = 0; i < p.sets(); i++) sets.add(new LoggedSet(START.minusDays(3), i, load, p.low(), null));
        for (int i = 0; i < p.sets(); i++) sets.add(new LoggedSet(START, i, load, p.high(), null));
        return sets;
    }

    private static String row(String id, String lifter, Result r, Result setback) {
        return String.format(
            Locale.ROOT,
            "%-16s %-14s %7.1f%% %10.2f %10s %10.1f%n",
            id,
            lifter,
            r.missed() * 100,
            r.loadVsCapacity(),
            setback == null ? "" : String.format(Locale.ROOT, "%.1f", setback.setbackMisses()),
            r.sessionsToNinetyPercent()
        );
    }

    /** Capacity reps at a load for a true one-rep max (Epley, inverted). */
    private static double capacity(double oneRepMax, double load) {
        return 30 * (oneRepMax / load - 1);
    }

    private static Result simulate(Planned planned, TrainingSetup setup, boolean adjustsStart, boolean setback, long seed) {
        Random random = new Random(seed * 7919 + planned.exercise().id().hashCode());
        Exercise e = planned.exercise();
        Progression.Implement implement = Progression.Implement.of(e);
        double estimate = Progression.startingLoadKg(e, setup);
        // the max that the starting estimate implicitly assumes: its load is about right for the top of the range plus two
        double assumedMax = estimate * (1 + (planned.high() + 2) / 30.0);

        int sessions = 0;
        int missed = 0;
        double ratioSum = 0;
        int ratioCount = 0;
        double setbackMissSum = 0;
        double toNinetySum = 0;
        for (int lifter = 0; lifter < LIFTERS; lifter++) {
            double max = assumedMax * (0.6 + 1.2 * random.nextDouble());
            List<LoggedSet> history = new ArrayList<>();
            int setbackMisses = 0;
            int reachedNinety = SESSIONS;
            for (int k = 0; k < SESSIONS; k++) {
                LocalDate date = START.plusDays(k * 7L / 3);
                double week = k / 3.0;
                double trueMax = max * (1 + 0.01 * Math.min(week, 8) + 0.005 * Math.max(0, week - 8));
                boolean ill = setback && k >= 27 && k < 33;
                if (ill) trueMax *= 0.88;
                double today = trueMax * (1 + 0.04 * (2 * random.nextDouble() - 1));

                Target target = Progression.next(planned, history, setup, false);
                double load = target.weightKg();
                if (k == 0 && adjustsStart) {
                    double own = trueMax / (1 + (planned.low() + 2.5) / 30.0) * (1 + 0.15 * (2 * random.nextDouble() - 1));
                    load = implement.roundDown(own, false);
                }
                boolean miss = false;
                for (int set = 0; set < planned.sets(); set++) {
                    int can = (int) Math.floor(capacity(today, load) - 0.5 * set);
                    boolean testSet = k == 0 && set == planned.sets() - 1;
                    int reps = Math.max(0, testSet ? can - Progression.RESERVE : Math.min(target.reps(), can));
                    if (reps < planned.low()) miss = true;
                    history.add(new LoggedSet(date, set, load, reps, null));
                }
                double heaviestForLow = trueMax / (1 + planned.low() / 30.0);
                if (reachedNinety == SESSIONS && load >= 0.9 * heaviestForLow / (1 + (planned.high() - planned.low()) / 30.0)) {
                    reachedNinety = k;
                }
                if (k > 0) {
                    sessions++;
                    if (miss) missed++;
                }
                if (ill || (setback && k >= 33 && k < 36)) {
                    if (miss) setbackMisses++;
                }
                if (k >= SESSIONS - 12 && !ill) {
                    ratioSum += load / heaviestForLow;
                    ratioCount++;
                }
            }
            setbackMissSum += setbackMisses;
            toNinetySum += reachedNinety;
        }
        return new Result((double) missed / sessions, ratioSum / ratioCount, setbackMissSum / LIFTERS, toNinetySum / LIFTERS);
    }
}
