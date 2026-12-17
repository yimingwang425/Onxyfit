package com.yxw1268.fyp.service.plan;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;

/**
 * What training and food logs say about the last few weeks, beside the scale: whether the main
 * lifts are going up or down, and how much protein was actually eaten. Pure: built from numbers
 * the caller reads out of the logs.
 *
 * @param liftsTracked compound lifts with enough sessions in the window to tell a direction
 * @param liftsDown of those, lifts whose estimated max fell by more than {@link #DOWN_PCT}
 * @param liftsUp of those, lifts whose estimated max rose by more than {@link #UP_PCT}
 * @param proteinPerKg average protein per kg of body weight over the days with food logged, or null
 * @param proteinDays how many days that average is over
 * @param waistChangeCm how the waist moved over the last four weeks, or null without two
 *     measurements far enough apart
 */
public record BodySignals(int liftsTracked, int liftsDown, int liftsUp, Double proteinPerKg, int proteinDays, Double waistChangeCm) {
    public static final BodySignals NONE = new BodySignals(0, 0, 0, null, 0, null);

    public BodySignals(int liftsTracked, int liftsDown, int liftsUp, Double proteinPerKg, int proteinDays) {
        this(liftsTracked, liftsDown, liftsUp, proteinPerKg, proteinDays, null);
    }

    /** Days of waist measurements looked back over. */
    public static final int WAIST_WINDOW_DAYS = 35;
    /** The first and last measurement must be at least this far apart. */
    static final int MIN_WAIST_SPAN_DAYS = 14;
    /** A tape measure reads to about half a centimetre, so smaller changes are not called. */
    public static final double WAIST_CHANGE_CM = 1.0;

    public BodySignals withWaist(Double waistChangeCm) {
        return new BodySignals(liftsTracked, liftsDown, liftsUp, proteinPerKg, proteinDays, waistChangeCm);
    }

    /**
     * The waist change over four weeks: the least-squares slope through the measurements of the
     * window, times 28 days. Null with fewer than two measurements at least two weeks apart.
     */
    public static Double waistChange(NavigableMap<LocalDate, Double> waistByDay, LocalDate today) {
        NavigableMap<LocalDate, Double> recent = waistByDay.subMap(today.minusDays(WAIST_WINDOW_DAYS - 1L), true, today, true);
        if (recent.size() < 2 || java.time.temporal.ChronoUnit.DAYS.between(recent.firstKey(), recent.lastKey()) < MIN_WAIST_SPAN_DAYS) {
            return null;
        }
        LocalDate first = recent.firstKey();
        double mx = 0;
        double my = 0;
        for (Map.Entry<LocalDate, Double> e : recent.entrySet()) {
            mx += java.time.temporal.ChronoUnit.DAYS.between(first, e.getKey());
            my += e.getValue();
        }
        mx /= recent.size();
        my /= recent.size();
        double sxy = 0;
        double sxx = 0;
        for (Map.Entry<LocalDate, Double> e : recent.entrySet()) {
            double dx = java.time.temporal.ChronoUnit.DAYS.between(first, e.getKey()) - mx;
            sxy += dx * (e.getValue() - my);
            sxx += dx * dx;
        }
        return Math.round(sxy / sxx * 28 * 10) / 10.0;
    }

    /** The waist is clearly smaller than four weeks ago. */
    public boolean waistDown() {
        return waistChangeCm != null && waistChangeCm <= -WAIST_CHANGE_CM;
    }

    /** The waist is clearly bigger: 2 cm or more in four weeks. */
    public boolean waistUpFast() {
        return waistChangeCm != null && waistChangeCm >= 2 * WAIST_CHANGE_CM;
    }

    /** Days of training looked back over. */
    public static final int STRENGTH_WINDOW_DAYS = 28;
    /** Sessions of a lift in the window needed to call its direction. */
    static final int MIN_SESSIONS = 3;
    static final double DOWN_PCT = 5;
    static final double UP_PCT = 2.5;
    /** Days with food logged needed for the protein average to mean something. */
    public static final int MIN_PROTEIN_DAYS = 3;

    /**
     * @param e1rmByLift for each compound lift, the best estimated one-rep max of each day it was done
     * @param proteinByDay protein eaten on each day with enough food logged to count
     * @param weightKg current body weight
     */
    public static BodySignals of(Map<String, NavigableMap<LocalDate, Double>> e1rmByLift, Map<LocalDate, Double> proteinByDay, double weightKg) {
        int tracked = 0;
        int down = 0;
        int up = 0;
        for (NavigableMap<LocalDate, Double> days : e1rmByLift.values()) {
            if (days.size() < MIN_SESSIONS) {
                continue;
            }
            List<Double> values = new ArrayList<>(days.values());
            // the first two sessions against the last two, so one off day doesn't decide it
            double early = (values.get(0) + values.get(1)) / 2;
            double late = (values.get(values.size() - 1) + values.get(values.size() - 2)) / 2;
            double change = 100 * (late - early) / early;
            tracked++;
            if (change < -DOWN_PCT) {
                down++;
            } else if (change > UP_PCT) {
                up++;
            }
        }
        Double protein = null;
        if (proteinByDay.size() >= MIN_PROTEIN_DAYS && weightKg > 0) {
            double avg = proteinByDay.values().stream().mapToDouble(Double::doubleValue).average().orElse(0);
            protein = Math.round(avg / weightKg * 10) / 10.0;
        }
        return new BodySignals(tracked, down, up, protein, proteinByDay.size(), null);
    }

    /** Most tracked lifts are falling. */
    public boolean strengthFalling() {
        return liftsDown >= 2 && liftsDown > liftsUp;
    }

    /** Enough lifts tracked and none falling. */
    public boolean strengthHolding() {
        return liftsTracked >= 2 && liftsDown == 0;
    }
}
