package com.yxw1268.fyp.service.plan;

import com.yxw1268.fyp.domain.enumeration.Goal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;

/**
 * The weekly review: whether the plan is working, whether a miss was in the doing or in the plan,
 * what the last six weeks show about this user, and the one thing to work on next.
 *
 * Pure and deterministic. It returns codes and numbers, which the app puts into words; no language
 * model decides or writes any of it. Where there is too little logged to tell, it says so.
 */
public final class WeekReview {

    private WeekReview() {}

    // ------------------------------------------------------------------ what goes in

    /**
     * One past day.
     *
     * @param planned the plan had a session on it
     * @param trained the user trained
     * @param targetKcal what the plan asked for that day, given whether they trained; null before the first plan
     * @param targetProteinG as above
     * @param loggedKcal what they ate, null unless enough was logged for the day to count
     * @param loggedProteinG as above
     */
    public record Day(
        LocalDate date,
        boolean planned,
        boolean trained,
        Integer targetKcal,
        Integer targetProteinG,
        Double loggedKcal,
        Double loggedProteinG,
        Double weightKg,
        boolean waist
    ) {
        boolean foodCounts() {
            return loggedKcal != null && targetKcal != null && targetKcal > 0;
        }

        double kcalGap() {
            return loggedKcal - targetKcal;
        }

        int index() {
            return date.getDayOfWeek().getValue() % 7;
        }

        boolean weekend() {
            return index() == 0 || index() == 6;
        }
    }

    /**
     * @param goal the goal the plan may work toward (see {@link SafeGoal})
     * @param gentle no calorie limits, weigh-ins or tape measures as something to work on: minors, health
     *     conditions, underweight
     * @param weightKg the latest body weight, 0 when unknown
     * @param weeklyChangeKg the weight trend at the end of the week, null when it can't be read yet
     * @param scale the direction the scale readings show by themselves, null as above
     * @param weighInsNeeded weigh-ins still missing before it can
     * @param sessionsNext the sessions this week's plan has
     */
    public record Input(
        Goal goal,
        boolean gentle,
        double weightKg,
        Double weeklyChangeKg,
        Slope scale,
        int weighInsNeeded,
        BodySignals signals,
        int sessionsNext
    ) {}

    /** A straight line through the scale readings of the last four weeks: its slope a week, and how far off that may be (one SD). */
    public record Slope(double kgPerWeek, double sdKg) {}

    // ------------------------------------------------------------------ what comes out

    /** Something the logs show. {@code good}: it helped; otherwise it held the user back. */
    public record Finding(String code, boolean good, Map<String, Object> params) {}

    /** One thing to work on for a week: do {@code kind} {@code target} times. */
    public record Focus(String kind, int target) {}

    /** How a focus went, or is going. */
    public record FocusResult(String kind, int target, int done) {
        public boolean met() {
            return done >= target;
        }
    }

    /** The week in numbers; averages are null when no day counts. */
    public record Numbers(
        int planned,
        int trained,
        int foodDays,
        Integer avgKcal,
        Integer avgTargetKcal,
        Integer avgProteinG,
        Integer avgTargetProteinG,
        int weighIns
    ) {}

    /** @param options what to work on this week, the engine's pick first */
    public record Result(
        LocalDate from,
        LocalDate to,
        String verdict,
        String cause,
        Double weeklyChangeKg,
        int weighInsNeeded,
        Numbers week,
        Numbers before,
        List<Finding> findings,
        List<Focus> options,
        FocusResult last
    ) {}

    // verdicts
    public static final String EARLY = "early"; // too few weigh-ins to tell
    public static final String UNSURE = "unsure"; // enough weigh-ins, but they swing too much to tell
    public static final String WORKING = "working"; // weight moves the way the goal asks
    public static final String RECOMP = "recomp"; // weight still, waist down, lifts holding
    public static final String FAST = "fast"; // the right way, faster than is good
    public static final String STALLED = "stalled"; // it should move and doesn't
    public static final String AWAY = "away"; // it moves the other way
    public static final String STEADY = "steady"; // it should hold and does
    public static final String DRIFTING = "drifting"; // it should hold and doesn't

    // causes, for the verdicts that ask for one
    public static final String ATE_OVER = "ate_over";
    public static final String ATE_UNDER = "ate_under";
    public static final String PLAN_OFF = "plan_off"; // eaten as planned, so the plan's estimate was off
    public static final String UNLOGGED = "unlogged"; // too few food days to tell the two apart

    // things to work on
    public static final String SESSIONS = "sessions";
    public static final String PROTEIN = "protein";
    public static final String EAT_ENOUGH = "eat_enough";
    public static final String ON_TARGET = "on_target";
    public static final String WEEKEND = "weekend";
    public static final String LOG_FOOD = "log_food";
    public static final String WEIGH = "weigh";
    public static final String WAIST = "waist";
    public static final List<String> KINDS = List.of(SESSIONS, PROTEIN, EAT_ENOUGH, ON_TARGET, WEEKEND, LOG_FOOD, WEIGH, WAIST);

    /** Weight moving less than this a week, in kg, is standing still when it should move ... */
    static final double STILL_KG = 0.15;
    /** ... and more than this is moving when it should stand still. */
    static final double DRIFT_KG = 0.25;
    /** A direction counts when the scale's own slope is this many SDs from flat; standing still, when that slope is known this well. */
    static final double CLEAR_SDS = 1.64;
    static final double STILL_SD_KG = 0.25;
    static final double MIN_SCATTER_KG = 0.4;
    /** Eating within this share of the target is eating as planned. */
    static final double AS_PLANNED = 0.07;
    /** The days whose food explains a weight trend, and how many of them have to be logged to say so. */
    static final int CAUSE_DAYS = 14;
    static final int MIN_CAUSE_DAYS = 5;
    /** Days patterns are looked for in. */
    public static final int PATTERN_DAYS = 42;
    static final int MIN_WEEKEND_DAYS = 4;
    static final int MIN_WEEKDAYS = 6;
    static final double WEEKEND_GAP_KCAL = 250;
    /** How many standard errors apart weekends and weekdays have to be. */
    static final double WEEKEND_ERRORS = 2.5;
    /** The chance of so uneven a miss count by luck, over all training weekdays together. */
    static final double WEEKDAY_CHANCE = 0.10;
    static final int MIN_FOOD_DAYS = 3;
    static final double LOW_PROTEIN = 0.85;
    static final double LOW_KCAL = 0.85;
    static final double PROTEIN_MET = 0.9;
    static final double KCAL_MET = 0.9;
    static final double KCAL_WITHIN = 0.1;
    static final int MAX_OPTIONS = 3;

    // ------------------------------------------------------------------ the review

    /**
     * @param days the {@link #PATTERN_DAYS} days up to and including the last day of the week, any order
     * @param to the last day (Saturday) of the week reviewed
     * @param last what the user had chosen to work on that week, or null
     */
    public static Result of(Input in, List<Day> days, LocalDate to, Focus last) {
        LocalDate from = to.minusDays(6);
        List<Day> known = days.stream().filter(d -> !d.date().isAfter(to) && d.date().isAfter(to.minusDays(PATTERN_DAYS))).toList();
        List<Day> week = known.stream().filter(d -> !d.date().isBefore(from)).toList();
        List<Day> before = known.stream().filter(d -> d.date().isBefore(from) && !d.date().isBefore(from.minusDays(7))).toList();
        Numbers now = numbers(week);

        String verdict = verdict(in);
        String cause = cause(in, verdict, known.stream().filter(d -> d.date().isAfter(to.minusDays(CAUSE_DAYS))).toList());
        List<Finding> findings = findings(in, known, week, now);
        FocusResult result = last == null ? null : progress(last, week);
        return new Result(
            from,
            to,
            verdict,
            cause,
            in.weeklyChangeKg() == null ? null : Math.round(in.weeklyChangeKg() * 100) / 100.0,
            in.weighInsNeeded(),
            now,
            before.stream().anyMatch(d -> d.planned() || d.trained() || d.foodCounts() || d.weightKg() != null) ? numbers(before) : null,
            findings,
            options(in, verdict, cause, findings, week, now, result),
            result
        );
    }

    /**
     * What the weight says about the goal, if the scale readings bear it out. The trend starts from
     * what the plan expects, so in the first weeks it leans that way: in simulation, one in five
     * users who were really gaining would have been told the plan works (WeekReviewSimulationTest).
     */
    static String verdict(Input in) {
        String verdict = reading(in);
        Slope scale = in.scale();
        if (EARLY.equals(verdict) || scale == null) {
            return EARLY;
        }
        boolean clear =
            switch (verdict) {
                case STALLED, RECOMP, STEADY -> scale.sdKg() <= STILL_SD_KG && Math.abs(scale.kgPerWeek()) <= 2 * STILL_KG;
                default -> Math.signum(in.weeklyChangeKg()) * scale.kgPerWeek() > Math.max(STILL_KG, CLEAR_SDS * scale.sdKg());
            };
        return clear ? verdict : UNSURE;
    }

    /** The slope of the scale readings over the last four weeks, or null with too few of them. */
    public static Slope slope(List<LogEntry> logs, LocalDate today) {
        Double perWeek = PlanEngine.weeklyWeightTrend(logs, today);
        if (perWeek == null) {
            return null;
        }
        List<LogEntry> points = logs
            .stream()
            .filter(l -> l.weightKg() != null && !l.date().isBefore(today.minusDays(PlanEngine.TREND_WINDOW_DAYS)) && !l.date().isAfter(today))
            .toList();
        ToDoubleFunction<LogEntry> day = l -> ChronoUnit.DAYS.between(l.date(), today);
        double meanDay = points.stream().mapToDouble(day).average().orElse(0);
        double meanKg = points.stream().mapToDouble(LogEntry::weightKg).average().orElse(0);
        double sxx = 0;
        double off = 0;
        for (LogEntry p : points) {
            double dx = day.applyAsDouble(p) - meanDay;
            double residual = p.weightKg() - meanKg + (perWeek / 7) * dx;
            sxx += dx * dx;
            off += residual * residual;
        }
        // a few readings can sit on a line by luck, so the scatter is never taken as less than a usual one
        double scatter = Math.max(MIN_SCATTER_KG, Math.sqrt(off / (points.size() - 2)));
        return new Slope(perWeek, 7 * scatter / Math.sqrt(sxx));
    }

    private static String reading(Input in) {
        Double change = in.weeklyChangeKg();
        if (change == null || in.goal() == null) {
            return EARLY;
        }
        BodySignals s = in.signals();
        if (in.goal() == Goal.MAINTAIN) {
            return Math.abs(change) <= DRIFT_KG ? STEADY : DRIFTING;
        }
        boolean losing = in.goal() == Goal.LOSE;
        double wanted = losing ? -change : change;
        double tooFast = (losing ? PlanEngine.FAST_LOSS_SHARE : PlanEngine.FAST_GAIN_SHARE) * in.weightKg();
        if (wanted < STILL_KG && losing && wanted > -STILL_KG && s.waistDown() && !s.strengthFalling()) {
            return RECOMP;
        }
        if (wanted <= -STILL_KG) {
            return AWAY;
        }
        if (wanted < STILL_KG) {
            return STALLED;
        }
        return in.weightKg() > 0 && wanted > tooFast ? FAST : WORKING;
    }

    /** Whether the food log explains the weight being off, or the plan's own estimate does. */
    static String cause(Input in, String verdict, List<Day> recent) {
        if (List.of(EARLY, UNSURE, WORKING, RECOMP, STEADY).contains(verdict)) {
            return null;
        }
        List<Day> food = recent.stream().filter(Day::foodCounts).toList();
        if (food.size() < MIN_CAUSE_DAYS) {
            return UNLOGGED;
        }
        double gap = average(food, Day::kcalGap) / average(food, d -> d.targetKcal());
        // is the user heavier than the plan meant them to be, or lighter?
        boolean heavier =
            switch (verdict) {
                case FAST -> in.goal() == Goal.GAIN;
                case DRIFTING -> in.weeklyChangeKg() > 0;
                default -> in.goal() == Goal.LOSE;
            };
        if (heavier && gap > AS_PLANNED) {
            return ATE_OVER;
        }
        return !heavier && gap < -AS_PLANNED ? ATE_UNDER : PLAN_OFF;
    }

    // ------------------------------------------------------------------ what the logs show

    private static List<Finding> findings(Input in, List<Day> known, List<Day> week, Numbers now) {
        List<Finding> found = new ArrayList<>();
        BodySignals s = in.signals();
        if (now.planned() > 0 && now.trained() >= now.planned()) {
            found.add(new Finding("all_sessions", true, params("n", now.trained())));
        }
        if (s.liftsTracked() >= 2 && s.liftsUp() > 0 && !s.strengthFalling()) {
            found.add(new Finding("lifts_up", true, params("up", s.liftsUp(), "tracked", s.liftsTracked())));
        } else if (in.goal() == Goal.LOSE && s.strengthHolding()) {
            found.add(new Finding("lifts_hold", true, params("tracked", s.liftsTracked())));
        }
        if (s.waistDown() && in.goal() != Goal.GAIN && !in.gentle()) {
            found.add(new Finding("waist_down", true, params("cm", -s.waistChangeCm())));
        }
        boolean enoughFood = now.foodDays() >= MIN_FOOD_DAYS;
        if (enoughFood && now.avgProteinG() >= PROTEIN_MET * now.avgTargetProteinG()) {
            found.add(new Finding("protein_ok", true, params("days", now.foodDays(), "avg", now.avgProteinG(), "target", now.avgTargetProteinG())));
        }

        if (enoughFood && now.avgKcal() < LOW_KCAL * now.avgTargetKcal()) {
            found.add(new Finding("ate_little", false, params("days", now.foodDays(), "avg", now.avgKcal(), "target", now.avgTargetKcal())));
        }
        if (s.strengthFalling()) {
            found.add(new Finding("lifts_down", false, params("down", s.liftsDown(), "tracked", s.liftsTracked())));
        }
        Finding missed = missedWeekday(known);
        if (missed != null) {
            found.add(missed);
        }
        Finding weekend = in.gentle() ? null : weekend(in.goal(), known);
        if (weekend != null) {
            found.add(weekend);
        }
        if (enoughFood && now.avgProteinG() < LOW_PROTEIN * now.avgTargetProteinG()) {
            found.add(new Finding("protein_low", false, params("days", now.foodDays(), "avg", now.avgProteinG(), "target", now.avgTargetProteinG())));
        }
        return List.copyOf(found);
    }

    /** Eating clearly more on weekends than on weekdays, against what each day asked for (for GAIN, less). */
    static Finding weekend(Goal goal, List<Day> known) {
        List<Double> ends = known.stream().filter(d -> d.foodCounts() && d.weekend()).map(Day::kcalGap).toList();
        List<Double> days = known.stream().filter(d -> d.foodCounts() && !d.weekend()).map(Day::kcalGap).toList();
        if (ends.size() < MIN_WEEKEND_DAYS || days.size() < MIN_WEEKDAYS) {
            return null;
        }
        double difference = mean(ends) - mean(days);
        double error = Math.sqrt(variance(ends) / ends.size() + variance(days) / days.size());
        double wrongWay = goal == Goal.GAIN ? -difference : difference;
        double offTarget = goal == Goal.GAIN ? -mean(ends) : mean(ends);
        // a weekend that lands on target is no problem, however little the week holds
        if (wrongWay < WEEKEND_GAP_KCAL || wrongWay < WEEKEND_ERRORS * error || offTarget < WEEKEND_GAP_KCAL / 2) {
            return null;
        }
        return new Finding(
            goal == Goal.GAIN ? "weekend_under" : "weekend_over",
            false,
            params("weekend", round10(mean(ends)), "weekday", round10(mean(days)), "weekendDays", ends.size(), "weekdays", days.size())
        );
    }

    /** A weekday whose session is missed far more often than the others', beyond what luck does (Fisher's exact test). */
    static Finding missedWeekday(List<Day> known) {
        int[] planned = new int[7];
        int[] missed = new int[7];
        for (Day d : known) {
            if (d.planned()) {
                planned[d.index()]++;
                if (!d.trained() && !madeUp(d, known)) {
                    missed[d.index()]++;
                }
            }
        }
        int allPlanned = 0;
        int allMissed = 0;
        int weekdays = 0;
        for (int i = 0; i < 7; i++) {
            allPlanned += planned[i];
            allMissed += missed[i];
            weekdays += planned[i] > 0 ? 1 : 0;
        }
        int worst = -1;
        double chance = WEEKDAY_CHANCE;
        for (int i = 0; i < 7; i++) {
            if (missed[i] < 3 || 2 * missed[i] <= planned[i]) {
                continue;
            }
            double p = weekdays * atLeast(missed[i], planned[i], allMissed, allPlanned);
            if (p < chance) {
                chance = p;
                worst = i;
            }
        }
        return worst < 0
            ? null
            : new Finding(
                  "missed_weekday",
                  false,
                  params(
                      "day",
                      worst,
                      "missed",
                      missed[worst],
                      "planned",
                      planned[worst],
                      "otherDone",
                      allPlanned - planned[worst] - (allMissed - missed[worst]),
                      "otherPlanned",
                      allPlanned - planned[worst]
                  )
              );
    }

    /** The session was done a day earlier or later, on a day without one of its own. */
    private static boolean madeUp(Day day, List<Day> known) {
        return known.stream().anyMatch(d -> d.trained() && !d.planned() && Math.abs(ChronoUnit.DAYS.between(d.date(), day.date())) == 1);
    }

    /** The chance that {@code n} draws out of {@code total}, of which {@code marked} are marked, hold {@code k} marked or more. */
    static double atLeast(int k, int n, int marked, int total) {
        double sum = 0;
        for (int i = k; i <= Math.min(n, marked); i++) {
            if (n - i <= total - marked) {
                sum += Math.exp(logChoose(marked, i) + logChoose(total - marked, n - i) - logChoose(total, n));
            }
        }
        return sum;
    }

    private static double logChoose(int n, int k) {
        double sum = 0;
        for (int i = 1; i <= k; i++) {
            sum += Math.log(n - k + i) - Math.log(i);
        }
        return sum;
    }

    // ------------------------------------------------------------------ what to work on

    /**
     * What to offer, most useful first: eating enough before anything else, then what explains a miss,
     * then turning up, then what would let the next review say more. Targets sit just above what the
     * user managed last week, so they can be met.
     */
    private static List<Focus> options(
        Input in,
        String verdict,
        String cause,
        List<Finding> findings,
        List<Day> week,
        Numbers now,
        FocusResult last
    ) {
        Predicate<String> has = code -> findings.stream().anyMatch(f -> f.code().equals(code));
        List<Focus> options = new ArrayList<>();
        if (has.test("ate_little") || ATE_UNDER.equals(cause)) {
            add(options, foodDays(EAT_ENOUGH, week));
        }
        if (!in.gentle() && ATE_OVER.equals(cause) && in.goal() != Goal.GAIN) {
            add(options, has.test("weekend_over") ? weekendDays(week) : foodDays(ON_TARGET, week));
        }
        int sessions = in.sessionsNext();
        if (sessions > 0 && now.trained() < Math.min(sessions, now.planned())) {
            add(options, new Focus(SESSIONS, Math.min(sessions, now.trained() + 1)));
        }
        if (has.test("protein_low")) {
            add(options, foodDays(PROTEIN, week));
        }
        if (has.test("weekend_over")) {
            add(options, weekendDays(week));
        }
        if (!in.gentle()) {
            if ((EARLY.equals(verdict) || UNSURE.equals(verdict)) && now.weighIns() < 3) {
                add(options, new Focus(WEIGH, 3));
            }
            if (STALLED.equals(verdict) && in.goal() == Goal.LOSE && in.signals().waistChangeCm() == null) {
                add(options, new Focus(WAIST, 1));
            }
        }
        if (UNLOGGED.equals(cause) || now.foodDays() < MIN_FOOD_DAYS) {
            add(options, new Focus(LOG_FOOD, Math.min(5, Math.max(MIN_FOOD_DAYS, now.foodDays() + 1))));
        }
        if (sessions > 0) {
            add(options, new Focus(SESSIONS, sessions));
        }
        // what was missed last week comes back smaller, not the same again
        return options
            .stream()
            .limit(MAX_OPTIONS)
            .map(o ->
                last != null && !last.met() && last.kind().equals(o.kind()) && o.target() >= last.target() && last.target() > 1
                    ? new Focus(o.kind(), Math.max(1, Math.min(o.target(), last.done() + 1)))
                    : o
            )
            .toList();
    }

    private static void add(List<Focus> options, Focus focus) {
        if (options.stream().noneMatch(o -> o.kind().equals(focus.kind()))) {
            options.add(focus);
        }
    }

    private static Focus foodDays(String kind, List<Day> week) {
        return new Focus(kind, Math.min(5, Math.max(MIN_FOOD_DAYS, progress(new Focus(kind, 1), week).done() + 1)));
    }

    private static Focus weekendDays(List<Day> week) {
        return new Focus(WEEKEND, Math.min(2, progress(new Focus(WEEKEND, 1), week).done() + 1));
    }

    /** How often what the focus asks was done on these days. */
    public static FocusResult progress(Focus focus, List<Day> days) {
        Predicate<Day> counts =
            switch (focus.kind()) {
                case SESSIONS -> Day::trained;
                case PROTEIN -> d ->
                    d.loggedProteinG() != null && d.targetProteinG() != null && d.loggedProteinG() >= PROTEIN_MET * d.targetProteinG();
                case EAT_ENOUGH -> d -> d.foodCounts() && d.loggedKcal() >= KCAL_MET * d.targetKcal();
                case ON_TARGET -> WeekReview::onTarget;
                case WEEKEND -> d -> d.weekend() && onTarget(d);
                case LOG_FOOD -> Day::foodCounts;
                case WEIGH -> d -> d.weightKg() != null;
                case WAIST -> Day::waist;
                default -> d -> false;
            };
        return new FocusResult(focus.kind(), focus.target(), (int) days.stream().filter(counts).count());
    }

    private static boolean onTarget(Day d) {
        return d.foodCounts() && Math.abs(d.kcalGap()) <= KCAL_WITHIN * d.targetKcal();
    }

    // ------------------------------------------------------------------ helpers

    private static Numbers numbers(List<Day> days) {
        List<Day> food = days.stream().filter(Day::foodCounts).toList();
        List<Day> protein = food.stream().filter(d -> d.loggedProteinG() != null && d.targetProteinG() != null).toList();
        return new Numbers(
            (int) days.stream().filter(Day::planned).count(),
            (int) days.stream().filter(Day::trained).count(),
            food.size(),
            food.isEmpty() ? null : (int) Math.round(average(food, Day::loggedKcal)),
            food.isEmpty() ? null : (int) Math.round(average(food, d -> d.targetKcal())),
            protein.isEmpty() ? null : (int) Math.round(average(protein, Day::loggedProteinG)),
            protein.isEmpty() ? null : (int) Math.round(average(protein, d -> d.targetProteinG())),
            (int) days.stream().map(Day::weightKg).filter(Objects::nonNull).count()
        );
    }

    private static double average(List<Day> days, ToDoubleFunction<Day> of) {
        return days.stream().mapToDouble(of).average().orElse(0);
    }

    private static double mean(List<Double> values) {
        return values.stream().mapToDouble(Double::doubleValue).average().orElse(0);
    }

    private static double variance(List<Double> values) {
        double mean = mean(values);
        return values.stream().mapToDouble(v -> (v - mean) * (v - mean)).sum() / Math.max(1, values.size() - 1);
    }

    private static int round10(double value) {
        return (int) Math.round(value / 10) * 10;
    }

    private static Map<String, Object> params(Object... pairs) {
        Map<String, Object> params = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            params.put((String) pairs[i], pairs[i + 1]);
        }
        return params;
    }
}
