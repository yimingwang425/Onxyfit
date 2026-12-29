package com.yxw1268.fyp.service.plan;

import com.yxw1268.fyp.domain.enumeration.ActivityLevel;
import com.yxw1268.fyp.domain.enumeration.DietPref;
import com.yxw1268.fyp.domain.enumeration.Goal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.Predicate;

/**
 * Simulated users who behave like people, for checking whether calorie targets really come closer to
 * the person over months. Unlike the well-behaved users of {@link AdaptationSimulationTest} they
 * lose a kilo of water when a diet starts, some have a monthly cycle, water swings last for days,
 * some eat more than planned or hardly follow the plan at all, food logs miss part of what was
 * eaten, and some stop weighing themselves for weeks.
 *
 * <p>The numbers behind them are assumptions written down here, not measurements of our users.
 */
final class LifelikeUsers {

    static final int WEEKS = 26;
    private static final Instant START = Instant.parse("2026-01-04T00:00:00Z");

    /** How a person treats the plan's calories. */
    enum Eats {
        /** to plan, give or take 5% */
        TO_PLAN,
        /** 8 to 15% more than planned, whatever is planned */
        MORE,
        /** half way between the plan and what they are used to */
        HALF_WAY,
        /** about what they are used to: the plan changes little */
        AS_BEFORE,
    }

    /** How rough the world is: water, scale, and how far people are from the formula. */
    record World(long seed, int users, double water, double noise, double formulaSd) {
        static final World USUAL = new World(42, 2000, 1, 1, 0.12);

        World seed(long other) {
            return new World(other, users, water, noise, formulaSd);
        }
    }

    /** One person: what they are like, and how each week went. */
    static final class Person {

        Eats eats;
        Goal goal;
        boolean logsFood;
        boolean pauses;
        boolean cycle;
        double weighInsPerWeek;
        /** The week's target minus the one a perfect estimate of this person would give. */
        final double[] targetError = new double[WEEKS + 1];
        /** The calorie balance the person ended up in minus the one the plan intends. */
        final double[] balanceError = new double[WEEKS + 1];
        /** How much the target moved that week. */
        final double[] move = new double[WEEKS + 1];
        final double[] target = new double[WEEKS + 1];
        final List<List<String>> reasons = new ArrayList<>();
    }

    private LifelikeUsers() {}

    static List<Person> live(World world, boolean adapts) {
        // each person has their own random numbers, so they can live side by side
        return java.util.stream.IntStream.range(0, world.users())
            .parallel()
            .mapToObj(i -> one(world, new Random(world.seed() * 1_000_003 + i), adapts))
            .toList();
    }

    private static Person one(World world, Random r, boolean adapts) {
        Person p = new Person();
        boolean male = r.nextBoolean();
        int age = 20 + r.nextInt(36);
        double height = (male ? 176 : 163) + r.nextGaussian() * (male ? 7 : 6);
        double g = r.nextDouble();
        p.goal = g < 0.6 ? Goal.LOSE : g < 0.8 ? Goal.MAINTAIN : Goal.GAIN;
        double bmi = p.goal == Goal.LOSE ? 24 + r.nextDouble() * 9 : 19 + r.nextDouble() * 6;
        double tissue = bmi * Math.pow(height / 100, 2);
        ActivityLevel activity = ActivityLevel.values()[r.nextInt(4)];
        double factor = 1 + clamp(r.nextGaussian() * world.formulaSd(), -0.3, 0.3);

        double e = r.nextDouble();
        p.eats = e < 0.45 ? Eats.TO_PLAN : e < 0.70 ? Eats.MORE : e < 0.90 ? Eats.HALF_WAY : Eats.AS_BEFORE;
        double bias = p.eats == Eats.MORE ? 1.08 + 0.07 * r.nextDouble() : 1 + r.nextGaussian() * 0.03;
        double follows = p.eats == Eats.HALF_WAY ? 0.5 : p.eats == Eats.AS_BEFORE ? 0.1 : 1;
        p.logsFood = r.nextDouble() < 0.6;
        double logShare = p.logsFood ? 0.3 + 0.6 * r.nextDouble() : 0;
        double missed = clamp(0.10 + r.nextGaussian() * 0.10, 0, 0.35);
        p.weighInsPerWeek = new double[] { 1, 2, 3, 6 }[r.nextInt(4)];
        p.pauses = r.nextDouble() < 0.25;
        int pauseFrom = 8 + r.nextInt(8);
        int pauseTo = pauseFrom + 3 + r.nextInt(7);

        double dietWater =
            (p.goal == Goal.LOSE ? -1.0 : p.goal == Goal.GAIN ? 0.6 : 0) * Math.max(0, 1 + 0.4 * r.nextGaussian()) * tissue / 75 * world.water();
        p.cycle = !male && age < 50 && r.nextDouble() < 0.7;
        double cycleKg = p.cycle ? Math.abs(0.7 + 0.4 * r.nextGaussian()) * world.water() : 0;
        int phase = r.nextInt(28);
        double swing = 0;

        double habit = formula(age, height, tissue, male, activity, p.goal) * factor;
        double deficit = 0;
        double measured = tissue;
        List<LogEntry> logs = new ArrayList<>();
        PlanTargets plan = PlanEngine.build(input(age, height, measured, male, activity, p.goal), AdaptiveState.INITIAL);
        Instant created = START;
        for (int week = 0; week <= WEEKS; week++) {
            Instant now = START.plus(7L * week, ChronoUnit.DAYS);
            if (week > 0) {
                PlanTargets next = PlanEngine.build(
                    input(age, height, measured, male, activity, p.goal),
                    adapts ? learned(plan, created, logs, now, p.goal, measured) : AdaptiveState.INITIAL
                );
                List<PlanDetails.PastWeek> history = plan.details().historyAfter(LocalDate.ofInstant(created, ZoneOffset.UTC));
                p.move[week] = Math.abs(next.caloriesKcal() - plan.caloriesKcal());
                plan = new PlanTargets(
                    next.caloriesKcal(),
                    next.proteinG(),
                    next.carbsG(),
                    next.fatG(),
                    next.workoutType(),
                    next.workoutIntensity(),
                    next.details().withHistory(history)
                );
                created = now;
            }
            double burns = formula(age, height, tissue, male, activity, p.goal) * factor - 0.15 * deficit;
            p.target[week] = plan.caloriesKcal();
            p.targetError[week] = plan.caloriesKcal() - rightTarget(burns, p.goal, floor(age, height, tissue, male));
            boolean pausing = p.pauses && week >= pauseFrom && week < pauseTo;
            double eats = bias * (follows * plan.caloriesKcal() + (1 - follows) * habit);
            p.balanceError[week] = eats - burns - (plan.caloriesKcal() - plan.details().maintenanceKcal());

            LocalDate monday = LocalDate.ofInstant(now, ZoneOffset.UTC);
            for (int day = 0; day < 7; day++) {
                int t = 7 * week + day;
                double planned = plan.details().days().get(day).calories();
                double eaten = bias * (follows * planned + (1 - follows) * habit) + (pausing ? 250 : 0) + r.nextGaussian() * 200;
                double burned = formula(age, height, tissue, male, activity, p.goal) * factor - 0.15 * deficit;
                deficit += (burned - eaten - deficit) / 21;
                tissue += (eaten - burned) / PlanEngine.KCAL_PER_KG;
                swing = 0.7 * swing + Math.sqrt(1 - 0.49) * 0.35 * world.noise() * r.nextGaussian();
                int inCycle = Math.floorMod(t + phase, 28);
                double water =
                    dietWater * (1 - Math.exp(-(t + 1) / 5.0)) + cycleKg * Math.exp(-Math.pow((inCycle - 14) / 4.0, 2)) + swing;
                double scale = r.nextGaussian();
                boolean logs1 = r.nextDouble() < logShare;
                double logError = r.nextGaussian();
                boolean weighs = r.nextDouble() < p.weighInsPerWeek / 7;
                if (logs1 && !pausing) {
                    logs.add(new LogEntry(monday.plusDays(day), null, false, null, eaten * (1 - missed) * (1 + 0.10 * logError)));
                }
                if (weighs && !pausing) {
                    measured = tissue + water + 0.35 * world.noise() * scale;
                    logs.add(new LogEntry(monday.plusDays(day + 1), measured, false));
                }
            }
        }
        return p;
    }

    /** What PlanService does with a week's logs. */
    private static AdaptiveState learned(PlanTargets plan, Instant created, List<LogEntry> logs, Instant now, Goal goal, double weight) {
        AdaptiveState state = PlanEngine.adapt(plan.details(), created, logs, now, Lang.EN);
        return PlanEngine.crossCheck(
            state,
            goal,
            PlanEngine.weeklyTissueChange(plan.details(), LocalDate.ofInstant(created, ZoneOffset.UTC), logs, LocalDate.ofInstant(now, ZoneOffset.UTC)),
            weight,
            BodySignals.NONE,
            plan.details().calorieAdjustmentKcal(),
            Lang.EN
        );
    }

    /** The target the plan would set if it knew exactly what this person burns. */
    private static double rightTarget(double burns, Goal goal, double floor) {
        double target =
            switch (goal) {
                case LOSE -> burns - Math.min(0.20 * burns, 500);
                case GAIN -> burns + Math.min(0.10 * burns, 300);
                default -> burns;
            };
        return Math.max(floor, target);
    }

    private static double floor(int age, double height, double weight, boolean male) {
        return Math.max(PlanEngine.bmr(input(age, height, weight, male, ActivityLevel.LIGHT, Goal.LOSE)), male ? 1500 : 1200);
    }

    private static PlanInput input(int age, double height, double weight, boolean male, ActivityLevel activity, Goal goal) {
        return new PlanInput(age, height, weight, male, activity, goal, DietPref.BALANCED);
    }

    private static double formula(int age, double height, double weight, boolean male, ActivityLevel activity, Goal goal) {
        double f = new double[] { 1.2, 1.375, 1.55, 1.725, 1.9 }[activity.ordinal()];
        return PlanEngine.bmr(input(age, height, weight, male, activity, goal)) * f;
    }

    static double clamp(double v, double min, double max) {
        return Math.max(min, Math.min(max, v));
    }

    // ------------------------------------------------------------------ reading the results

    record Summary(int people, double median, double within150, double tooLow, double balance, double move) {}

    /** At one week: how far targets are from right, and how many are more than 200 kcal too low. */
    static Summary at(List<Person> people, int week, Predicate<Person> who) {
        List<Person> group = people.stream().filter(who).toList();
        double[] error = group.stream().mapToDouble(p -> Math.abs(p.targetError[week])).sorted().toArray();
        double[] balance = group.stream().mapToDouble(p -> Math.abs(p.balanceError[week])).sorted().toArray();
        int n = group.size();
        return new Summary(
            n,
            error[n / 2],
            100.0 * group.stream().filter(p -> Math.abs(p.targetError[week]) <= 150).count() / n,
            100.0 * group.stream().filter(p -> p.targetError[week] < -200).count() / n,
            balance[n / 2],
            group.stream().mapToDouble(p -> p.move[Math.max(1, week)]).average().orElse(0)
        );
    }

    static String table(String title, List<Person> people) {
        StringBuilder out = new StringBuilder("\n" + title + "\n");
        out.append(String.format("  %-34s %5s | %-23s | %-19s | %-19s | %-19s | move/wk%n", "", "n", "target off, median", "within 150 kcal %", ">200 too low %", "balance off"));
        out.append(String.format("  %-34s %5s | %5s %5s %5s %5s | %4s %4s %4s %4s | %4s %4s %4s %4s | %4s %4s %4s %4s | wk12%n", "week", "", 0, 4, 12, 26, 0, 4, 12, 26, 0, 4, 12, 26, 0, 4, 12, 26));
        row(out, "everybody", people, p -> true);
        for (Eats e : Eats.values()) {
            row(out, "eats " + e, people, p -> p.eats == e);
        }
        row(out, "follows, losing", people, p -> p.eats == Eats.TO_PLAN && p.goal == Goal.LOSE);
        row(out, "follows, 1 weigh-in a week", people, p -> p.eats == Eats.TO_PLAN && p.weighInsPerWeek == 1);
        row(out, "follows, 3+ weigh-ins, no pause", people, p -> p.eats == Eats.TO_PLAN && p.weighInsPerWeek >= 3 && !p.pauses);
        row(out, "follows, pauses for weeks", people, p -> p.eats == Eats.TO_PLAN && p.pauses);
        row(out, "follows, monthly cycle", people, p -> p.eats == Eats.TO_PLAN && p.cycle);
        row(out, "overeats, logs food", people, p -> p.eats != Eats.TO_PLAN && p.logsFood);
        row(out, "overeats, no food log", people, p -> p.eats != Eats.TO_PLAN && !p.logsFood);
        return out.toString();
    }

    private static void row(StringBuilder out, String name, List<Person> people, Predicate<Person> who) {
        Summary[] s = new Summary[] { at(people, 0, who), at(people, 4, who), at(people, 12, who), at(people, 26, who) };
        out.append(
            String.format(
                "  %-34s %5d | %5.0f %5.0f %5.0f %5.0f | %4.0f %4.0f %4.0f %4.0f | %4.0f %4.0f %4.0f %4.0f | %4.0f %4.0f %4.0f %4.0f | %4.0f%n",
                name, s[0].people(),
                s[0].median(), s[1].median(), s[2].median(), s[3].median(),
                s[0].within150(), s[1].within150(), s[2].within150(), s[3].within150(),
                s[0].tooLow(), s[1].tooLow(), s[2].tooLow(), s[3].tooLow(),
                s[0].balance(), s[1].balance(), s[2].balance(), s[3].balance(),
                s[2].move()
            )
        );
    }

}
