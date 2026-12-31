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
 * @param changes the sentences of {@code reasons} that say what last week's logs changed; null when
 *     this plan did not follow a week that ran, or was made before they were kept apart
 * @param weightKg the body weight the formula was worked out for; null on plans made before it was kept
 * @param learned what was known about this person's real maintenance when the plan was made, or null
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
    List<PastWeek> targetHistory,
    List<String> changes,
    Double weightKg,
    Learned learned
) {
    public PlanDetails(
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
        List<PastWeek> targetHistory,
        List<String> changes
    ) {
        this(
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
            targetHistory,
            changes,
            null,
            null
        );
    }

    /** How many past plans are kept: enough to cover {@link EnergyModel#WINDOW_DAYS}. */
    static final int HISTORY_KEPT = 10;

    /**
     * What an earlier plan asked for.
     *
     * @param from the day that plan started, yyyy-MM-dd (a string, so plan JSON needs no date support)
     * @param calories its target for each weekday, 0 = Sunday
     * @param proteins its protein target for each weekday, in g; null on weeks kept before it was
     * @param sessions its session for each weekday, "Rest" without one; null on weeks kept before it was
     * @param formulaKcal the formula's maintenance then, @param weightKg the weight it was for, and
     * @param learned what was known about the person then; null on weeks kept before they were
     */
    public record PastWeek(
        String from,
        List<Integer> calories,
        List<Integer> proteins,
        List<String> sessions,
        Integer formulaKcal,
        Double weightKg,
        Learned learned
    ) {
        public PastWeek(LocalDate from, List<Integer> calories) {
            this(from.toString(), calories, null, null);
        }

        public PastWeek(String from, List<Integer> calories, List<Integer> proteins, List<String> sessions) {
            this(from, calories, proteins, sessions, null, null, null);
        }

        static PastWeek of(LocalDate from, PlanDetails plan) {
            List<DayTarget> days = plan.days();
            return new PastWeek(
                from.toString(),
                days.stream().map(DayTarget::calories).toList(),
                days.stream().map(DayTarget::proteinG).toList(),
                days.stream().map(DayTarget::session).toList(),
                plan.formulaMaintenanceKcal(),
                plan.weightKg(),
                plan.learned()
            );
        }

        public LocalDate fromDate() {
            return LocalDate.parse(from);
        }
    }

    public PlanDetails withHistory(List<PastWeek> history) {
        return with(history, changes);
    }

    public PlanDetails withChanges(List<String> changes) {
        return with(targetHistory, changes);
    }

    private PlanDetails with(List<PastWeek> history, List<String> changes) {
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
            history,
            changes,
            weightKg,
            learned
        );
    }

    /**
     * The history a plan that follows this one carries: this plan's own history with this plan
     * added, as followed from the day it started.
     */
    public List<PastWeek> historyAfter(LocalDate started) {
        List<PastWeek> history = new ArrayList<>(targetHistory == null ? List.of() : targetHistory);
        history.removeIf(w -> !w.fromDate().isBefore(started));
        history.add(PastWeek.of(started, this));
        return List.copyOf(history.subList(Math.max(0, history.size() - HISTORY_KEPT), history.size()));
    }
}
