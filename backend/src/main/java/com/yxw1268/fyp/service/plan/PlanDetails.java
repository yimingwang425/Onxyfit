package com.yxw1268.fyp.service.plan;

import java.time.LocalDate;
import java.util.ArrayList;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;

/**
 * Everything a plan was built from, stored with the plan as JSON. Besides the per-day targets shown
 * to the user it carries the adaptive state, so next week's plan can continue from it.
 *
 * @param formulaMaintenanceKcal maintenance calories from the population formula alone
 * @param maintenanceKcal maintenance calories actually used (formula + what was learned about this user)
 * @param calorieAdjustmentKcal the learned correction to the formula
 * @param trainingOffset steps the training load was moved down from the default because sessions were missed
 * @param reasons plain-language explanations of how the plan was derived and why it changed
 * @param recoveryWeek whether volume is reduced this week because the user reported being run down
 * @param weekConstraint what the user asked for this week only, or null
 * @param targetHistory the calorie targets of the plans before this one, oldest first, so the
 *     energy model knows what was planned on each past day; null on plans made before it existed
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PlanDetails(
    int formulaMaintenanceKcal,
    int maintenanceKcal,
    int calorieAdjustmentKcal,
    int trainingOffset,
    int sessionsPerWeek,
    int sessionKcal,
    List<DayTarget> days,
    List<String> reasons,
    boolean recoveryWeek,
    WeekConstraint weekConstraint,
    List<PastWeek> targetHistory
) {
    /** How many past plans are kept: enough to cover {@link EnergyModel#WINDOW_DAYS}. */
    static final int HISTORY_KEPT = 10;

    /**
     * The daily calorie targets of an earlier plan.
     *
     * @param from the day that plan started, yyyy-MM-dd (a string, so plan JSON needs no date support)
     * @param calories its target for each weekday, 0 = Sunday
     */
    public record PastWeek(String from, List<Integer> calories) {
        public PastWeek(LocalDate from, List<Integer> calories) {
            this(from.toString(), calories);
        }

        public LocalDate fromDate() {
            return LocalDate.parse(from);
        }
    }

    public PlanDetails withHistory(List<PastWeek> history) {
        return new PlanDetails(
            formulaMaintenanceKcal,
            maintenanceKcal,
            calorieAdjustmentKcal,
            trainingOffset,
            sessionsPerWeek,
            sessionKcal,
            days,
            reasons,
            recoveryWeek,
            weekConstraint,
            history
        );
    }

    /**
     * The history a plan that follows this one carries: this plan's own history with this plan
     * added, as followed from the day it started.
     */
    public List<PastWeek> historyAfter(LocalDate started) {
        List<PastWeek> history = new ArrayList<>(targetHistory == null ? List.of() : targetHistory);
        history.removeIf(w -> !w.fromDate().isBefore(started));
        history.add(new PastWeek(started, days.stream().map(DayTarget::calories).toList()));
        return List.copyOf(history.subList(Math.max(0, history.size() - HISTORY_KEPT), history.size()));
    }
}
