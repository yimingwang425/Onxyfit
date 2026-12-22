package com.yxw1268.fyp.service.plan;

import static org.assertj.core.api.Assertions.assertThat;

import com.yxw1268.fyp.domain.enumeration.Goal;
import com.yxw1268.fyp.service.plan.WeekReview.Day;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

/**
 * How often the weekly review says something that isn't so, on simulated users whose truth is known:
 * patterns found where there are none, and a verdict against the real direction of the weight.
 * The numbers are in docs/weekly-review.md.
 */
class WeekReviewSimulationTest {

    private static final int USERS = 4000;
    private static final LocalDate SAT = WeekReviewTest.SAT;

    // ------------------------------------------------------------------ patterns

    private static List<Day> user(Random random, double weekendExtra, int loggedPerWeek, double missFriday, double missOther) {
        List<Day> days = new ArrayList<>();
        double habit = 150 * random.nextGaussian(); // eats a little over or under target all the time
        for (int back = WeekReview.PATTERN_DAYS - 1; back >= 0; back--) {
            LocalDate date = SAT.minusDays(back);
            int dow = date.getDayOfWeek().getValue() % 7;
            boolean planned = dow == 1 || dow == 3 || dow == 5;
            boolean trained = planned && random.nextDouble() >= (dow == 5 ? missFriday : missOther);
            boolean logged = random.nextDouble() < loggedPerWeek / 7.0;
            double kcal = 2000 + habit + 350 * random.nextGaussian() + (dow == 0 || dow == 6 ? weekendExtra : 0);
            days.add(new Day(date, planned, trained, 2000, 150, logged ? kcal : null, logged ? 150.0 : null, null, false));
        }
        return days;
    }

    private static double share(double weekendExtra, int logged, double missFriday, double missOther, boolean weekend) {
        Random random = new Random(7);
        int found = 0;
        for (int i = 0; i < USERS; i++) {
            List<Day> days = user(random, weekendExtra, logged, missFriday, missOther);
            found += (weekend ? WeekReview.weekend(Goal.LOSE, days) : WeekReview.missedWeekday(days)) != null ? 1 : 0;
        }
        return found / (double) USERS;
    }

    @Test
    void patternsAreRarelyFoundWhereThereAreNone() {
        StringBuilder out = new StringBuilder("\n=== Weekly review: patterns found, " + USERS + " simulated users ===\n");
        out.append("weekend eating, days logged a week:   3      5      7\n");
        for (double extra : new double[] { 0, 300, 500, 700 }) {
            out.append(String.format(Locale.ROOT, "  real weekend extra %3.0f kcal     ", extra));
            for (int logged : new int[] { 3, 5, 7 }) {
                double share = share(extra, logged, 0.1, 0.1, true);
                out.append(String.format(Locale.ROOT, " %4.1f%% ", 100 * share));
                if (extra == 0) {
                    assertThat(share).as("weekend false alarms, %d days logged", logged).isLessThan(0.05);
                }
            }
            out.append('\n');
        }
        out.append("a weekday missed too often (chance of missing Friday / the others):\n");
        for (double[] miss : new double[][] { { 0.1, 0.1 }, { 0.3, 0.3 }, { 0.5, 0.5 }, { 0.6, 0.1 }, { 0.8, 0.1 }, { 0.8, 0.3 } }) {
            double share = share(0, 5, miss[0], miss[1], false);
            out.append(String.format(Locale.ROOT, "  %.0f%% / %.0f%%: %4.1f%%%n", 100 * miss[0], 100 * miss[1], 100 * share));
            if (miss[0] == miss[1]) {
                assertThat(share).as("weekday false alarms at %s", miss[0]).isLessThan(0.05);
            }
        }
        System.out.println(out);
        assertThat(share(500, 5, 0.1, 0.1, true)).isGreaterThan(0.6);
        assertThat(share(0, 5, 0.8, 0.1, false)).isGreaterThan(0.6);
    }

    // ------------------------------------------------------------------ the verdict

    private static Map<String, Double> verdicts(double truePerWeek, int weeks, int weighInsPerWeek) {
        Random random = new Random(11);
        Map<String, Double> shares = new TreeMap<>();
        for (int i = 0; i < USERS; i++) {
            double maintenance = 2500 * (1 + 0.1 * random.nextGaussian());
            double eaten = maintenance + truePerWeek * PlanEngine.KCAL_PER_KG / 7;
            double weight = 80;
            double water = 0;
            List<EnergyModel.Day> days = new ArrayList<>();
            LocalDate from = SAT.minusDays(7L * weeks - 1);
            for (LocalDate d = from; !d.isAfter(SAT); d = d.plusDays(1)) {
                weight += (eaten + 200 * random.nextGaussian() - maintenance) / PlanEngine.KCAL_PER_KG;
                water = 0.6 * water + 0.4 * random.nextGaussian();
                if (random.nextDouble() < weighInsPerWeek / 7.0) {
                    days.add(new EnergyModel.Day(d, Math.round((weight + water) * 10) / 10.0, null));
                }
            }
            // the plan meant to lose 0.5 kg a week by the formula, whatever this user really burns
            EnergyModel.Estimate e = EnergyModel.estimate(days, d -> 2500 - 0.5 * PlanEngine.KCAL_PER_KG / 7, 2500, SAT);
            Double change = e != null && e.trendReady() ? e.weeklyChangeKg() : null;
            String verdict = WeekReview.verdict(new WeekReview.Input(Goal.LOSE, false, 80, change, WeekReview.slope(days.stream().map(d -> new LogEntry(d.date(), d.weightKg(), false)).toList(), SAT), 0, BodySignals.NONE, 3));
            shares.merge(verdict, 1.0 / USERS, Double::sum);
        }
        return shares;
    }

    @Test
    void theVerdictRarelyContradictsWhatReallyHappens() {
        StringBuilder out = new StringBuilder("\n=== Weekly review: verdicts, goal lose, " + USERS + " simulated users ===\n");
        for (int weighIns : new int[] { 3, 5 }) {
            for (int weeks : new int[] { 3, 4, 6 }) {
                for (double real : new double[] { 0.3, 0, -0.3, -0.5 }) {
                    Map<String, Double> v = verdicts(real, weeks, weighIns);
                    out.append(String.format(Locale.ROOT, "%d weigh-ins a week, week %d, really %+.1f kg/week:", weighIns, weeks, real));
                    v.forEach((k, share) -> out.append(String.format(Locale.ROOT, "  %s %.1f%%", k, 100 * share)));
                    out.append('\n');
                    double right = v.getOrDefault("working", 0.0) + v.getOrDefault("fast", 0.0);
                    if (real == -0.5) {
                        assertThat(v.getOrDefault("stalled", 0.0) + v.getOrDefault("away", 0.0)).as("losing, told otherwise").isLessThan(0.05);
                    } else if (real == 0.3) {
                        assertThat(right).as("gaining, told it works").isLessThan(0.05);
                    }
                }
            }
        }
        System.out.println(out);
    }
}
