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
 * The scale reads that weight plus water, which comes in three kinds: the kilo or so that leaves in
 * the first days of a deficit (and comes with a surplus), swings that last for days, and what
 * differs from one morning to the next. A Kalman filter over (weight, maintenance, water swing, how
 * much water this person's diet moves) runs over the days, and a Rauch–Tung–Striebel smoother then goes back over them for the trend line.
 *
 * <p>Intake comes from the food log on days the user logged most of what they ate. On other days
 * it is assumed to be the plan's target, with much more uncertainty. Under-logging that is the same
 * every day ends up in the maintenance estimate. That is what we want, because targets are
 * followed in the same units the user logs in.
 *
 * <p>The starting point is what earlier plans had learned about this person, or, for somebody new,
 * the population formula at the spread real people show around it. With little data the estimate
 * stays there; each weigh-in pulls it toward what this person's body does. Pure: a function of its
 * arguments.
 */
public final class EnergyModel {

    static final double KCAL_PER_KG = PlanEngine.KCAL_PER_KG;
    /** Morning-to-morning difference of the scale (gut content, how it was used), kg. */
    static final double SCALE_SD_KG = 0.4;
    /** Water swings that last for days: their size, and how much of one is left the next day. */
    static final double SWING_SD_KG = 0.45;
    static final double SWING_KEPT = 0.8;
    /** Water that goes with a calorie deficit or comes with a surplus, kg per kcal a day, over some days. */
    static final double DIET_WATER_KG_PER_KCAL = 0.0018;
    static final double DIET_WATER_DAYS = 5;
    /** How much that differs between people, as a share of it. */
    static final double DIET_WATER_SD_SHARE = 0.6;
    /** How far a logged day's intake may be from what was really eaten, as a share of it. */
    static final double LOGGED_INTAKE_SD_SHARE = 0.15;
    static final double LOGGED_INTAKE_SD_MIN = 150;
    /** How far a day without a food log may be from the plan's target, kcal. */
    static final double PLANNED_INTAKE_SD = 300;
    /** How far a day before the first plan may be from what was burned, kcal. */
    static final double UNPLANNED_INTAKE_SD = 600;
    /** Day-to-day drift of real maintenance beside body weight (activity, adaptation), kcal. */
    static final double MAINTENANCE_DRIFT_SD = 6;
    /** What a kilo of body weight burns a day: 10 kcal at rest, times an ordinary activity factor. */
    static final double KCAL_PER_KG_CARRIED = 15;
    /** Spread of real maintenance around the population formula, as a share of it. */
    static final double PRIOR_SD_SHARE = 0.12;
    /** A formula that jumps by more than this share between two plans means the profile was changed. */
    static final double PROFILE_CHANGE_SHARE = 0.05;
    /** Days of history the estimate is built from. */
    public static final int WINDOW_DAYS = 56;

    /** Below this certainty (kcal, one SD) the maintenance estimate is not shown as a number. */
    static final double CONFIDENT_SD_KCAL = 200;

    private EnergyModel() {}

    /** How unsure the formula alone is, kcal, one SD. */
    public static int formulaSd(double formulaKcal) {
        return (int) Math.round(PRIOR_SD_SHARE * formulaKcal);
    }

    /**
     * One day of input.
     *
     * @param weightKg the scale reading, or null
     * @param loggedKcal what the food log says was eaten, only on days logged well enough to count, or null
     */
    public record Day(LocalDate date, Double weightKg, Double loggedKcal) {}

    /** The trend on one day: the scale reading if there was one, and the scale without its noise. */
    public record Point(LocalDate date, Double weightKg, double trendKg) {}

    /**
     * What the plans of the past asked for and knew.
     *
     * @param planned the calorie target of a date, or null when unknown
     * @param weeks the plans' starting points, oldest first, the present plan last; may be empty
     * @param firstPlan the day the first plan started, or null when it was long ago or is unknown
     */
    public record Past(Function<LocalDate, Double> planned, List<Known> weeks, LocalDate firstPlan) {
        static Past of(Function<LocalDate, Double> planned) {
            return new Past(planned, List.of(), null);
        }

        /**
         * Without what the plans had learned. That was read against the plans' targets, so it is no
         * starting point for an estimate that reads what was really eaten.
         */
        public Past formulaOnly() {
            return new Past(planned, weeks.stream().map(w -> new Known(w.from(), w.formulaKcal(), w.weightKg(), null)).toList(), firstPlan);
        }
    }

    /** What was known when one plan started: the formula, the weight it was for, and what had been learned. */
    record Known(LocalDate from, double formulaKcal, Double weightKg, Learned learned) {}

    /**
     * @param points every day from the first weigh-in to today
     * @param trendKg the scale today without its noise
     * @param weeklyChangeKg how that has moved per week, over the last two weeks or as much as there is
     * @param tissueWeeklyKg the same without the water a change of diet moves: what was really lost or gained
     * @param maintenanceKcal the estimated real maintenance
     * @param maintenanceSdKcal the uncertainty of that, one SD
     * @param formulaKcal the formula's maintenance, for comparison
     * @param weighIns the scale readings used
     * @param loggedDays the days whose intake came from the food log
     * @param spanDays days from the first weigh-in to the last
     */
    public record Estimate(
        List<Point> points,
        double trendKg,
        double weeklyChangeKg,
        double tissueWeeklyKg,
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

        Learned learned() {
            return new Learned((int) Math.round(maintenanceKcal), (int) Math.round(maintenanceSdKcal), trendKg);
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
        return estimate(days, Past.of(plannedKcal), formulaKcal, today, WINDOW_DAYS);
    }

    /** As above, knowing the earlier plans, over a window of the given length. */
    public static Estimate estimate(List<Day> days, Past past, double formulaKcal, LocalDate today, int windowDays) {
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
        double loggedGap = loggedGap(byDate, past.planned());

        double reference = byDate.get(first).weightKg();
        double[] start = startingPoint(past.weeks(), formulaKcal, first, reference);
        // x = weight at the start of the day, maintenance at the reference weight, water swing, and the
        // water a diet moves in this person, kg per kcal a day
        double[] x = { reference, start[0], 0, DIET_WATER_KG_PER_KCAL };
        double[][] p = diagonal(
            4, // wide, so the first reading itself sets it
            start[1] * start[1],
            SWING_SD_KG * SWING_SD_KG,
            Math.pow(DIET_WATER_SD_SHARE * DIET_WATER_KG_PER_KCAL, 2)
        );
        double k = 1 / KCAL_PER_KG;
        double[][] onPlan = diagonal(1 - KCAL_PER_KG_CARRIED * k, 1, SWING_KEPT, 1);
        onPlan[0][1] = -k;
        // before there was a plan nobody knows what was eaten, so those days say nothing about maintenance
        double[][] beforePlans = diagonal(1, 1, SWING_KEPT, 1);
        double[][][] steps = new double[n][][];

        // the balance the body's water has settled on, kcal: none before the first plan, all of it when that was long ago
        Double firstTarget = past.planned().apply(first);
        boolean settled = past.firstPlan() == null || ChronoUnit.DAYS.between(past.firstPlan(), first) > 3 * DIET_WATER_DAYS;
        double settledOn = settled && firstTarget != null ? firstTarget - start[0] : 0;

        double[][] filtered = new double[n][];
        double[][][] filteredCov = new double[n][][];
        double[][] predicted = new double[n][];
        double[][][] predictedCov = new double[n][][];
        double[] settledOnDay = new double[n];
        int weighIns = 0;
        int loggedDays = 0;

        for (int i = 0; i < n; i++) {
            LocalDate date = first.plusDays(i);
            Day day = byDate.get(date);
            if (i > 0) {
                // predict from yesterday's intake
                Day yesterday = byDate.get(date.minusDays(1));
                double burned = x[1] + KCAL_PER_KG_CARRIED * (x[0] - reference);
                boolean before = past.firstPlan() != null && date.minusDays(1).isBefore(past.firstPlan());
                double[][] f = onPlan;
                double intake;
                double intakeSd;
                if (yesterday != null && yesterday.loggedKcal() != null) {
                    intake = yesterday.loggedKcal();
                    intakeSd = Math.max(LOGGED_INTAKE_SD_MIN, LOGGED_INTAKE_SD_SHARE * intake);
                    loggedDays++;
                } else if (before) {
                    intake = burned;
                    intakeSd = UNPLANNED_INTAKE_SD;
                    f = beforePlans;
                } else {
                    Double planned = past.planned().apply(date.minusDays(1));
                    intake = planned != null ? planned + loggedGap : burned;
                    intakeSd = PLANNED_INTAKE_SD;
                }
                double balance = before ? 0 : intake - burned;
                settledOn += (balance - settledOn) / DIET_WATER_DAYS;

                x = new double[] { x[0] + (intake - burned) * k, x[1], SWING_KEPT * x[2], x[3] };
                steps[i] = f;
                p = times(times(f, p), transposed(f));
                p[0][0] += Math.pow(intakeSd * k, 2);
                p[1][1] += MAINTENANCE_DRIFT_SD * MAINTENANCE_DRIFT_SD;
                p[2][2] += (1 - SWING_KEPT * SWING_KEPT) * SWING_SD_KG * SWING_SD_KG;
                double jump = profileChange(past.weeks(), date);
                if (jump != 0) {
                    double[] after = afterProfileChange(x[1], Math.sqrt(p[1][1]), jump, formulaKcal);
                    x[1] = after[0];
                    p[1][1] = after[1] * after[1];
                }
            }
            settledOnDay[i] = settledOn;
            predicted[i] = x.clone();
            predictedCov[i] = copy(p);

            if (day != null && day.weightKg() != null) {
                // the scale reads weight + swing + diet water
                double[] ph = new double[SIZE];
                for (int a = 0; a < SIZE; a++) {
                    ph[a] = p[a][0] + p[a][2] + settledOn * p[a][3];
                }
                double s = ph[0] + ph[2] + settledOn * ph[3] + SCALE_SD_KG * SCALE_SD_KG;
                double y = day.weightKg() - x[0] - x[2] - settledOn * x[3];
                for (int a = 0; a < SIZE; a++) {
                    x[a] += ph[a] / s * y;
                    for (int b = 0; b < SIZE; b++) {
                        p[a][b] -= ph[a] * ph[b] / s;
                    }
                }
                weighIns++;
                lastWeighIn = date;
            }
            filtered[i] = x.clone();
            filteredCov[i] = copy(p);
        }

        // Rauch–Tung–Striebel: carry later weigh-ins back, so the trend line isn't lagging
        double[] tissue = new double[n];
        double[] line = new double[n];
        double[] later = filtered[n - 1];
        tissue[n - 1] = later[0];
        line[n - 1] = later[0] + settledOnDay[n - 1] * later[3];
        for (int i = n - 2; i >= 0; i--) {
            double[][] gain = times(times(filteredCov[i], transposed(steps[i + 1])), inverse(predictedCov[i + 1]));
            double[] sm = filtered[i].clone();
            for (int a = 0; a < SIZE; a++) {
                for (int b = 0; b < SIZE; b++) {
                    sm[a] += gain[a][b] * (later[b] - predicted[i + 1][b]);
                }
            }
            tissue[i] = sm[0];
            line[i] = sm[0] + settledOnDay[i] * sm[3];
            later = sm;
        }

        List<Point> points = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            LocalDate date = first.plusDays(i);
            Day day = byDate.get(date);
            points.add(new Point(date, day == null ? null : day.weightKg(), round2(line[i])));
        }
        int back = Math.min(14, n - 1);
        double tissueWeekly = back == 0 ? 0 : (tissue[n - 1] - tissue[n - 1 - back]) * 7 / back;
        double weekly = back == 0 ? 0 : (line[n - 1] - line[n - 1 - back]) * 7 / back;

        return new Estimate(
            List.copyOf(points),
            round2(line[n - 1]),
            round2(weekly),
            round2(tissueWeekly),
            x[1] + KCAL_PER_KG_CARRIED * (x[0] - reference),
            Math.sqrt(p[1][1]),
            formulaKcal,
            weighIns,
            loggedDays,
            (int) ChronoUnit.DAYS.between(first, lastWeighIn)
        );
    }

    /**
     * Where the maintenance estimate starts on the first day, at that day's weight, and how unsure
     * it is: what the plan of that day had learned, else its formula.
     */
    private static double[] startingPoint(List<Known> weeks, double formulaKcal, LocalDate first, double weight) {
        Known then = null;
        for (Known w : weeks) {
            if (then == null || !w.from().isAfter(first)) {
                then = w;
            }
        }
        if (then == null) {
            return new double[] { formulaKcal, PRIOR_SD_SHARE * formulaKcal };
        }
        if (then.learned() != null && !then.from().isAfter(first)) {
            Learned l = then.learned();
            double drift = MAINTENANCE_DRIFT_SD * MAINTENANCE_DRIFT_SD * ChronoUnit.DAYS.between(then.from(), first);
            return new double[] {
                l.maintenanceKcal() + KCAL_PER_KG_CARRIED * (weight - l.weightKg()),
                Math.sqrt(l.sdKcal() * l.sdKcal() + drift),
            };
        }
        double at = then.weightKg() == null ? weight : then.weightKg();
        return new double[] { then.formulaKcal() + KCAL_PER_KG_CARRIED * (weight - at), PRIOR_SD_SHARE * then.formulaKcal() };
    }

    /** How far the formula jumped on the day a plan started from a changed profile, 0 on other days. */
    private static double profileChange(List<Known> weeks, LocalDate date) {
        for (int i = 1; i < weeks.size(); i++) {
            if (weeks.get(i).from().equals(date)) {
                return formulaJump(weeks.get(i - 1), weeks.get(i));
            }
        }
        return 0;
    }

    static double formulaJump(Known before, Known after) {
        if (before.weightKg() == null || after.weightKg() == null) {
            return 0;
        }
        double jump = after.formulaKcal() - before.formulaKcal() - KCAL_PER_KG_CARRIED * (after.weightKg() - before.weightKg());
        return Math.abs(jump) > PROFILE_CHANGE_SHARE * before.formulaKcal() ? jump : 0;
    }

    /**
     * The maintenance estimate and its SD after the profile was changed. Somebody who says they are
     * more active than they had said may have changed, or may have corrected a wrong answer their
     * weigh-ins had already made up for. So what was learned goes half way with the formula, and
     * becomes that much less sure; where nothing had been learned the formula is all there is.
     */
    static double[] afterProfileChange(double maintenance, double sd, double jump, double formulaKcal) {
        double prior = PRIOR_SD_SHARE * formulaKcal;
        double known = Math.max(0, 1 - (sd * sd) / (prior * prior));
        double kept = jump * known / 2;
        return new double[] { maintenance + jump - kept, Math.hypot(sd, kept) };
    }

    /** How much more than planned the logged days were, held back while there are only a few of them. */
    private static double loggedGap(java.util.Map<LocalDate, Day> byDate, Function<LocalDate, Double> planned) {
        double sum = 0;
        int days = 0;
        for (Day d : byDate.values()) {
            Double target = d.loggedKcal() == null ? null : planned.apply(d.date());
            if (target != null) {
                sum += d.loggedKcal() - target;
                days++;
            }
        }
        return sum / (days + 5);
    }

    // ------------------------------------------------------------------ small matrices

    private static final int SIZE = 4;

    private static double[][] diagonal(double... values) {
        double[][] a = new double[SIZE][SIZE];
        for (int i = 0; i < SIZE; i++) {
            a[i][i] = values[i];
        }
        return a;
    }

    private static double[][] times(double[][] a, double[][] b) {
        double[][] c = new double[SIZE][SIZE];
        for (int i = 0; i < SIZE; i++) {
            for (int k = 0; k < SIZE; k++) {
                for (int j = 0; j < SIZE; j++) {
                    c[i][j] += a[i][k] * b[k][j];
                }
            }
        }
        return c;
    }

    private static double[][] transposed(double[][] a) {
        double[][] t = new double[SIZE][SIZE];
        for (int i = 0; i < SIZE; i++) {
            for (int j = 0; j < SIZE; j++) {
                t[j][i] = a[i][j];
            }
        }
        return t;
    }

    private static double[][] copy(double[][] a) {
        return java.util.Arrays.stream(a).map(double[]::clone).toArray(double[][]::new);
    }

    /** Gauss–Jordan. The covariances inverted here are positive definite, so every pivot is above zero. */
    private static double[][] inverse(double[][] matrix) {
        double[][] a = copy(matrix);
        double[][] inv = diagonal(1, 1, 1, 1);
        for (int col = 0; col < SIZE; col++) {
            double pivot = a[col][col];
            for (int j = 0; j < SIZE; j++) {
                a[col][j] /= pivot;
                inv[col][j] /= pivot;
            }
            for (int row = 0; row < SIZE; row++) {
                double factor = a[row][col];
                if (row != col && factor != 0) {
                    for (int j = 0; j < SIZE; j++) {
                        a[row][j] -= factor * a[col][j];
                        inv[row][j] -= factor * inv[col][j];
                    }
                }
            }
        }
        return inv;
    }

    /**
     * What the plan and the ones before it asked for and knew.
     *
     * @param started the day the plan started, or null to use its targets for every day
     */
    public static Past pastOf(PlanDetails details, LocalDate started) {
        List<Known> weeks = new ArrayList<>();
        LocalDate firstPlan = null;
        if (details != null && started != null) {
            List<PlanDetails.PastWeek> history = details.targetHistory() == null ? List.of() : details.targetHistory();
            for (PlanDetails.PastWeek w : history) {
                if (w.formulaKcal() != null && w.fromDate().isBefore(started)) {
                    weeks.add(new Known(w.fromDate(), w.formulaKcal(), w.weightKg(), w.learned()));
                }
            }
            weeks.add(new Known(started, details.formulaMaintenanceKcal(), details.weightKg(), details.learned()));
            if (history.size() < PlanDetails.HISTORY_KEPT) {
                firstPlan = history.isEmpty() ? started : history.get(0).fromDate();
            }
        }
        return new Past(plannedFrom(details, started), List.copyOf(weeks), firstPlan);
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
