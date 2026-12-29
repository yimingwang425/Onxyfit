package com.yxw1268.fyp.service.plan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class EnergyModelTest {

    private static final LocalDate START = LocalDate.of(2026, 3, 1);

    /** A person eating `eats` a day against a real maintenance of `burns`, weighing in every `every` days. */
    private static List<EnergyModel.Day> person(double weight, double eats, double burns, int days, int every, double noise, Double logged) {
        Random random = new Random(7);
        List<EnergyModel.Day> out = new ArrayList<>();
        for (int i = 0; i < days; i++) {
            Double reading = i % every == 0 ? weight + random.nextGaussian() * noise : null;
            out.add(new EnergyModel.Day(START.plusDays(i), reading, logged));
            weight += (eats - burns) / EnergyModel.KCAL_PER_KG;
        }
        return out;
    }

    @Test
    void learnsMaintenanceFromTheScaleWhenTheFormulaIsOff() {
        // eats the 2000 planned, really burns 2500; the formula said 2300
        var days = person(80, 2000, 2500, 56, 2, 0.4, null);
        var e = EnergyModel.estimate(days, d -> 2000.0, 2300, START.plusDays(55));

        assertThat(e.maintenanceKcal()).isCloseTo(2500, within(80.0));
        assertThat(e.maintenanceReady()).isTrue();
        assertThat(e.weeklyChangeKg()).isCloseTo(-500 * 7 / 7700.0, within(0.15));
    }

    @Test
    void theFoodLogSeparatesWhatWasEatenFromWhatWasBurned() {
        // planned 2000 but really eats 2500, which the log shows; burns 2500, so the weight holds
        var days = person(70, 2500, 2500, 42, 1, 0.5, 2500.0);
        var fromLog = EnergyModel.estimate(days, d -> 2000.0, 2200, START.plusDays(41));
        assertThat(fromLog.maintenanceKcal()).isCloseTo(2500, within(100.0));
        assertThat(fromLog.loggedDays()).isEqualTo(41);

        // read against the plan alone, the same weigh-ins say maintenance is about what was planned
        var planOnly = EnergyModel.estimate(
            days.stream().map(d -> new EnergyModel.Day(d.date(), d.weightKg(), null)).toList(),
            d -> 2000.0,
            2200,
            START.plusDays(41)
        );
        assertThat(planOnly.maintenanceKcal()).isCloseTo(2000, within(150.0));
    }

    @Test
    void theTrendIsSteadierThanTheScale() {
        var days = person(90, 2000, 2000, 42, 1, 0.8, null);
        var e = EnergyModel.estimate(days, d -> 2000.0, 2000, START.plusDays(41));

        double rawSpread = spread(e.points().stream().filter(p -> p.weightKg() != null).mapToDouble(EnergyModel.Point::weightKg).toArray());
        double trendSpread = spread(e.points().stream().mapToDouble(EnergyModel.Point::trendKg).toArray());
        assertThat(trendSpread).isLessThan(rawSpread / 3);
        assertThat(e.trendKg()).isCloseTo(90, within(0.5));
        assertThat(e.points()).hasSize(42);
    }

    @Test
    void withTooLittleDataItIsNotReady() {
        assertThat(EnergyModel.estimate(List.of(), d -> 2000.0, 2000, START)).isNull();

        var days = person(80, 2000, 2300, 10, 3, 0.4, null);
        var e = EnergyModel.estimate(days, d -> 2000.0, 2000, START.plusDays(9));
        assertThat(e.trendReady()).isFalse();
        // and the estimate has barely left the formula
        assertThat(e.maintenanceKcal()).isCloseTo(2000, within(250.0));
    }

    @Test
    void pastPlansAreReadFromTheHistory() {
        List<DayTarget> days = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            days.add(new DayTarget(i, false, "Rest", 1800, 120, 200, 60));
        }
        PlanDetails details = new PlanDetails(2200, 2200, 0, 0, 0, 0, days, List.of(), false, null, null, null).withHistory(
            List.of(new PlanDetails.PastWeek(START, List.of(2100, 2100, 2100, 2100, 2100, 2100, 2100)))
        );
        var planned = EnergyModel.plannedFrom(details, START.plusDays(7));

        assertThat(planned.apply(START.plusDays(3))).isEqualTo(2100.0);
        assertThat(planned.apply(START.plusDays(8))).isEqualTo(1800.0);
        // before anything on record, the oldest known targets
        assertThat(planned.apply(START.minusDays(5))).isEqualTo(2100.0);

        List<PlanDetails.PastWeek> next = details.historyAfter(START.plusDays(7));
        assertThat(next).hasSize(2);
        assertThat(next.get(1).calories()).containsOnly(1800);
    }

    @Test
    void aKiloOfWaterInTheFirstDaysOfADietIsNotReadAsBurningMore() {
        // burns 2400, eats the 1900 planned, and loses a kilo of water in the first week on top
        List<EnergyModel.Day> days = new ArrayList<>();
        Random random = new Random(3);
        for (int i = 0; i < 21; i++) {
            double water = -1.0 * (1 - Math.exp(-i / 4.0));
            days.add(new EnergyModel.Day(START.plusDays(i), 80 - i * 500 / 7700.0 + water + random.nextGaussian() * 0.3, null));
        }
        LocalDate today = START.plusDays(20);
        var knowing = EnergyModel.estimate(days, new EnergyModel.Past(d -> 1900.0, List.of(), START), 2400, today, 56);
        var not = EnergyModel.estimate(days, d -> 1900.0, 2400, today);
        assertThat(knowing.maintenanceKcal()).isCloseTo(2400, within(150.0));
        assertThat(not.maintenanceKcal() - knowing.maintenanceKcal()).isGreaterThan(80);
        // the trend the user sees still shows the water; what was really lost doesn't
        assertThat(knowing.tissueWeeklyKg()).isGreaterThan(knowing.weeklyChangeKg());
    }

    @Test
    void whatWasLearnedSurvivesMonthsWithoutWeighing() {
        // learned long ago that this person burns 2700, not the formula's 2300; then no weigh-ins, now six again
        LocalDate back = START.plusDays(120);
        List<EnergyModel.Day> days = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            days.add(new EnergyModel.Day(back.plusDays(3L * i), 80.0, null));
        }
        var known = List.of(new EnergyModel.Known(START.plusDays(56), 2300, 80.0, new Learned(2700, 90, 80)));
        var e = EnergyModel.estimate(days, new EnergyModel.Past(d -> 2700.0, known, null), 2300, back.plusDays(16), 56);
        assertThat(e.maintenanceKcal()).isCloseTo(2700, within(80.0));
        assertThat(EnergyModel.estimate(days, d -> 2700.0, 2300, back.plusDays(16)).maintenanceKcal()).as("without it, back toward the formula").isLessThan(2620);
    }

    private static double spread(double[] values) {
        double mean = java.util.Arrays.stream(values).average().orElse(0);
        return Math.sqrt(java.util.Arrays.stream(values).map(v -> (v - mean) * (v - mean)).average().orElse(0));
    }
}
