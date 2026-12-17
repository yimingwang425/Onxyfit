package com.yxw1268.fyp.service.plan;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Estimates the user's true body weight and true maintenance calories, together, from the scale
 * and from what they ate.
 *
 * <p>The model is the energy balance. Each day, weight changes by (intake − maintenance) / 7700 kg.
 * The scale reads the true weight plus half a kilo or so of water and gut content. A two-state
 * Kalman filter (weight, maintenance) runs over the days, and a Rauch–Tung–Striebel smoother then
 * goes back over them for the trend line.
 *
 * <p>Intake comes from the food log on days the user logged most of what they ate. On other days
 * it is assumed to be the plan's target, with much more uncertainty. Under-logging that is the same
 * every day ends up in the maintenance estimate. That is what we want, because targets are
 * followed in the same units the user logs in.
 *
 * <p>The prior is the population formula, at the spread real people show around it. With little
 * data the estimate stays at the formula; each weigh-in pulls it toward what this person's body
 * does. Pure: a function of its arguments.
 */
public final class EnergyModel {

    static final double KCAL_PER_KG = PlanEngine.KCAL_PER_KG;
    /** Day-to-day scale fluctuation (water, gut content) around the true weight, kg. */
    static final double SCALE_SD_KG = 0.5;
    /** How far a logged day's intake may be from what was really eaten, as a share of it. */
    static final double LOGGED_INTAKE_SD_SHARE = 0.15;
    static final double LOGGED_INTAKE_SD_MIN = 150;
    /** How far a day without a food log may be from the plan's target, kcal. */
    static final double PLANNED_INTAKE_SD = 350;
    /** Day-to-day drift of real maintenance (weight change, activity), kcal. */
    static final double MAINTENANCE_DRIFT_SD = 6;
    /** Spread of real maintenance around the population formula, as a share of it. */
    static final double PRIOR_SD_SHARE = 0.10;
    /** Days of history the estimate is built from. */
    public static final int WINDOW_DAYS = 56;

    /** Below this certainty (kcal, one SD) the maintenance estimate is not shown as a number. */
    static final double CONFIDENT_SD_KCAL = 200;

    private EnergyModel() {}

    /**
     * One day of input.
     *
     * @param weightKg the scale reading, or null
     * @param loggedKcal what the food log says was eaten, only on days logged well enough to count, or null
     */
    public record Day(LocalDate date, Double weightKg, Double loggedKcal) {}

    /** The trend on one day: the scale reading if there was one, and the estimated true weight. */
    public record Point(LocalDate date, Double weightKg, double trendKg) {}

    /**
     * @param points every day from the first weigh-in to today
     * @param trendKg the estimated true weight today
     * @param weeklyChangeKg how the true weight has moved per week, over the last two weeks or as
     *     much as there is
     * @param maintenanceKcal the estimated real maintenance
     * @param maintenanceSdKcal the uncertainty of that, one SD
     * @param formulaKcal the formula the estimate started from
     * @param weighIns the scale readings used
     * @param loggedDays the days whose intake came from the food log
     * @param spanDays days from the first weigh-in to the last
     */
    public record Estimate(
        List<Point> points,
        double trendKg,
        double weeklyChangeKg,
        double maintenanceKcal,
        double maintenanceSdKcal,
        double formulaKcal,
        int weighIns,
        int loggedDays,
        int spanDays
    ) {
        /** Enough weigh-ins, far enough apart, to read a trend from them (the same rule the plan uses). */
        public boolean trendReady() {
            return weighIns >= PlanEngine.MIN_WEIGH_INS && spanDays >= PlanEngine.MIN_TREND_SPAN_DAYS;
        }

        /** The maintenance estimate is certain enough to show as a number. */
        public boolean maintenanceReady() {
            return trendReady() && maintenanceSdKcal <= CONFIDENT_SD_KCAL;
        }
    }

    /**
     * Run the model over the window ending today.
     *
     * @param days the days with a weigh-in or a food log, any order; days outside the window are ignored
     * @param plannedKcal the plan's calorie target for a date, used on days the food log doesn't cover
     * @param formulaKcal the formula's maintenance, the starting point
     * @return null when there is no weigh-in in the window
     */
    public static Estimate estimate(List<Day> days, Function<LocalDate, Double> plannedKcal, double formulaKcal, LocalDate today) {
        return estimate(days, plannedKcal, formulaKcal, today, WINDOW_DAYS);
    }

    /** As above, over a window of the given length: longer for a chart, {@link #WINDOW_DAYS} for targets. */
    public static Estimate estimate(List<Day> days, Function<LocalDate, Double> plannedKcal, double formulaKcal, LocalDate today, int windowDays) {
        LocalDate from = today.minusDays(windowDays - 1L);
        java.util.Map<LocalDate, Day> byDate = new java.util.TreeMap<>();
        for (Day d : days) {
            if (!d.date().isBefore(from) && !d.date().isAfter(today)) {
                byDate.merge(d.date(), d, (a, b) ->
                    new Day(a.date(), a.weightKg() != null ? a.weightKg() : b.weightKg(), a.loggedKcal() != null ? a.loggedKcal() : b.loggedKcal())
                );
            }
        }
        LocalDate first = byDate.values().stream().filter(d -> d.weightKg() != null).map(Day::date).findFirst().orElse(null);
        if (first == null) {
            return null;
        }
        LocalDate lastWeighIn = first;
        int n = (int) ChronoUnit.DAYS.between(first, today) + 1;

        double k = 1 / KCAL_PER_KG;
        // state: w = true weight at the start of the day, m = maintenance
        double w = byDate.get(first).weightKg();
        double m = formulaKcal;
        double a = 4; // var(w): wide, so the first reading itself sets it
        double b = 0; // cov(w, m)
        double c = Math.pow(PRIOR_SD_SHARE * formulaKcal, 2); // var(m)

        double[][] filtered = new double[n][];
        double[][] filteredCov = new double[n][];
        double[][] predicted = new double[n][];
        double[][] predictedCov = new double[n][];
        int weighIns = 0;
        int loggedDays = 0;

        for (int i = 0; i < n; i++) {
            LocalDate date = first.plusDays(i);
            Day day = byDate.get(date);
            if (i > 0) {
                // predict from yesterday's intake
                Day yesterday = byDate.get(date.minusDays(1));
                double intake;
                double intakeSd;
                if (yesterday != null && yesterday.loggedKcal() != null) {
                    intake = yesterday.loggedKcal();
                    intakeSd = Math.max(LOGGED_INTAKE_SD_MIN, LOGGED_INTAKE_SD_SHARE * intake);
                    loggedDays++;
                } else {
                    Double planned = plannedKcal.apply(date.minusDays(1));
                    intake = planned != null ? planned : m;
                    intakeSd = PLANNED_INTAKE_SD;
                }
                w = w + (intake - m) * k;
                double a2 = a - 2 * k * b + k * k * c + Math.pow(intakeSd * k, 2);
                double b2 = b - k * c;
                double c2 = c + MAINTENANCE_DRIFT_SD * MAINTENANCE_DRIFT_SD;
                a = a2;
                b = b2;
                c = c2;
            }
            predicted[i] = new double[] { w, m };
            predictedCov[i] = new double[] { a, b, c };

            if (day != null && day.weightKg() != null) {
                double s = a + SCALE_SD_KG * SCALE_SD_KG;
                double y = day.weightKg() - w;
                double kw = a / s;
                double km = b / s;
                w += kw * y;
                m += km * y;
                double a2 = a - a * a / s;
                double b2 = b - a * b / s;
                double c2 = c - b * b / s;
                a = a2;
                b = b2;
                c = c2;
                weighIns++;
                lastWeighIn = date;
            }
            filtered[i] = new double[] { w, m };
            filteredCov[i] = new double[] { a, b, c };
        }

        // Rauch–Tung–Striebel: carry later weigh-ins back, so the trend line isn't lagging
        double[] smoothedW = new double[n];
        double sw = filtered[n - 1][0];
        double sm = filtered[n - 1][1];
        smoothedW[n - 1] = sw;
        for (int i = n - 2; i >= 0; i--) {
            double[] pf = filteredCov[i];
            double[] pp = predictedCov[i + 1];
            // C = Pf F' Pp^-1, with F = [[1, -k], [0, 1]]
            double pfFt00 = pf[0] - k * pf[1];
            double pfFt01 = pf[1];
            double pfFt10 = pf[1] - k * pf[2];
            double pfFt11 = pf[2];
            double det = pp[0] * pp[2] - pp[1] * pp[1];
            double i00 = pp[2] / det;
            double i01 = -pp[1] / det;
            double i11 = pp[0] / det;
            double c00 = pfFt00 * i00 + pfFt01 * i01;
            double c01 = pfFt00 * i01 + pfFt01 * i11;
            double c10 = pfFt10 * i00 + pfFt11 * i01;
            double c11 = pfFt10 * i01 + pfFt11 * i11;
            double dw = sw - predicted[i + 1][0];
            double dm = sm - predicted[i + 1][1];
            sw = filtered[i][0] + c00 * dw + c01 * dm;
            sm = filtered[i][1] + c10 * dw + c11 * dm;
            smoothedW[i] = sw;
        }

        List<Point> points = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            LocalDate date = first.plusDays(i);
            Day day = byDate.get(date);
            points.add(new Point(date, day == null ? null : day.weightKg(), round2(smoothedW[i])));
        }
        int back = Math.min(14, n - 1);
        double weekly = back == 0 ? 0 : (smoothedW[n - 1] - smoothedW[n - 1 - back]) * 7 / back;

        return new Estimate(
            List.copyOf(points),
            round2(filtered[n - 1][0]),
            round2(weekly),
            filtered[n - 1][1],
            Math.sqrt(filteredCov[n - 1][2]),
            formulaKcal,
            weighIns,
            loggedDays,
            (int) ChronoUnit.DAYS.between(first, lastWeighIn)
        );
    }

    /**
     * The calorie target that was planned for each date: the plan's own per-weekday targets from
     * the day it started, the earlier plans it carries in its history before that.
     *
     * @param started the day the plan started, or null to use its targets for every day
     */
    public static Function<LocalDate, Double> plannedFrom(PlanDetails details, LocalDate started) {
        return date -> {
            if (details == null || details.days() == null || details.days().size() < 7) {
                return null;
            }
            int index = date.getDayOfWeek().getValue() % 7;
            if (started != null && date.isBefore(started) && details.targetHistory() != null && !details.targetHistory().isEmpty()) {
                PlanDetails.PastWeek week = details.targetHistory().get(0);
                for (PlanDetails.PastWeek w : details.targetHistory()) {
                    if (!w.fromDate().isAfter(date)) {
                        week = w;
                    }
                }
                if (week.calories() != null && week.calories().size() == 7) {
                    return (double) week.calories().get(index);
                }
            }
            return (double) details.days().get(index).calories();
        };
    }

    private static double round2(double v) {
        return Math.round(v * 100) / 100.0;
    }
}
