package com.yxw1268.fyp.service;

import com.yxw1268.fyp.domain.UserProfile;
import com.yxw1268.fyp.service.dto.PlanDTO;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Plan repair: when what was eaten today went off plan, the meals still to come are rescaled
 * (within limits, by the meal service's solver, no model call) so the day lands near its target.
 *
 * Logging is by exception: a planned meal earlier in the day that was not logged counts as eaten
 * as planned. Only the meals after the last logged one, and an unlogged snack, are adjusted.
 * An adjusted meal keeps the planned one under "original", so the change can be undone, and a
 * second repair starts again from the plan rather than shrinking an already adjusted meal further.
 */
@Service
public class PlanRepairService {

    private static final Logger LOG = LoggerFactory.getLogger(PlanRepairService.class);

    static final List<String> ORDER = List.of("breakfast", "lunch", "dinner", "snack");
    private static final Set<String> CHANGES = Set.of("adjusted", "partial");

    /**
     * status: "adjusted" (the day lands within 5% of target), "partial" (moved as far as allowed),
     * "on_track" (nothing to do), "not_possible" (nothing left to adjust), "no_plan" or "unavailable".
     * meals: slot -> the adjusted meal, with "before" (planned kcal). day: target, eaten, planned
     * and adjusted totals. assumedEaten: earlier planned meals that were not logged and are taken as eaten.
     */
    public record Proposal(
        String status,
        LocalDate date,
        Map<String, Object> day,
        Map<String, Map<String, Object>> meals,
        List<String> assumedEaten
    ) {
        public boolean changes() {
            return CHANGES.contains(status) && !meals.isEmpty();
        }
    }

    private final FoodLogService foodLogService;
    private final PlanService planService;
    private final MlServiceClient mlServiceClient;

    public PlanRepairService(FoodLogService foodLogService, PlanService planService, MlServiceClient mlServiceClient) {
        this.foodLogService = foodLogService;
        this.planService = planService;
        this.mlServiceClient = mlServiceClient;
    }

    public Proposal preview(UserProfile profile, LocalDate date) {
        return preview(profile, date, Set.of());
    }

    /**
     * skipped: slots the user says they skipped but that are not logged as skipped yet. They count
     * as eaten with nothing in them, so they are neither assumed eaten nor adjusted.
     */
    public Proposal preview(UserProfile profile, LocalDate date, Set<String> skipped) {
        FoodLogService.Day day = foodLogService.day(profile, date);
        Map<String, Map<String, Object>> planned = planService.currentMealsOfDay(profile, dayIndex(date));
        if (day.target() == null || planned.isEmpty()) {
            return new Proposal("no_plan", date, Map.of(), Map.of(), List.of());
        }
        Set<String> logged = day.entries().stream().map(FoodLogService.Entry::slot).filter(s -> s != null).collect(Collectors.toCollection(HashSet::new));
        logged.addAll(skipped);
        int lastLogged = -1;
        for (int i = 0; i < 3; i++) {
            if (logged.contains(ORDER.get(i))) {
                lastLogged = i;
            }
        }
        double eatenKcal = day.eaten().kcal();
        double eatenProtein = day.eaten().proteinG();
        Map<String, Map<String, Object>> rest = new LinkedHashMap<>();
        List<String> assumed = new ArrayList<>();
        for (int i = 0; i < ORDER.size(); i++) {
            String slot = ORDER.get(i);
            Map<String, Object> meal = planned.get(slot);
            if (meal == null || logged.contains(slot)) {
                continue;
            }
            Map<String, Object> basis = basis(meal);
            if (i < lastLogged) {
                // not logged, but a later meal is: taken as eaten as planned
                assumed.add(slot);
                eatenKcal += number(basis.get("calories"));
                eatenProtein += number(basis.get("macros") instanceof Map<?, ?> m ? m.get("p") : null);
            } else {
                rest.put(slot, basis);
            }
        }
        if (rest.isEmpty()) {
            Map<String, Object> dayNumbers = new LinkedHashMap<>();
            dayNumbers.put("targetKcal", day.target().kcal());
            dayNumbers.put("eatenKcal", Math.round(eatenKcal));
            return new Proposal("not_possible", date, dayNumbers, Map.of(), assumed);
        }
        Map<String, Object> request = new HashMap<>();
        request.put("meals", rest);
        request.put("eatenKcal", eatenKcal);
        request.put("eatenProteinG", eatenProtein);
        request.put("targetKcal", day.target().kcal());
        request.put("targetProteinG", day.target().proteinG());
        Map<String, Object> response;
        try {
            response = mlServiceClient.rebalance(request);
        } catch (RuntimeException e) {
            LOG.warn("Plan repair call failed: {}", e.getMessage());
            return new Proposal("unavailable", date, Map.of(), Map.of(), assumed);
        }
        String status = response.get("status") instanceof String s ? s : "unavailable";
        Map<String, Object> dayNumbers = response.get("day") instanceof Map<?, ?> d ? stringMap(d) : Map.of();
        Map<String, Map<String, Object>> meals = new LinkedHashMap<>();
        if (response.get("meals") instanceof Map<?, ?> m) {
            for (String slot : ORDER) {
                if (m.get(slot) instanceof Map<?, ?> meal && rest.containsKey(slot)) {
                    meals.put(slot, stringMap(meal));
                }
            }
        }
        return new Proposal(status, date, dayNumbers, meals, assumed);
    }

    /**
     * Work the repair out again and put it into the plan. Empty when there is nothing to change.
     */
    public Optional<Applied> apply(UserProfile profile, LocalDate date) {
        return apply(profile, date, Set.of());
    }

    /** As apply, recording the skipped meals first. */
    public Optional<Applied> apply(UserProfile profile, LocalDate date, Set<String> skipped) {
        Proposal proposal = preview(profile, date, skipped);
        skipped.forEach(slot -> foodLogService.logSkipped(profile, date, slot));
        if (!proposal.changes()) {
            return Optional.empty();
        }
        Map<String, Map<String, Object>> planned = planService.currentMealsOfDay(profile, dayIndex(date));
        PlanDTO plan = null;
        for (Map.Entry<String, Map<String, Object>> e : proposal.meals().entrySet()) {
            Map<String, Object> current = planned.get(e.getKey());
            if (current == null) {
                continue;
            }
            Map<String, Object> original = basis(current);
            Map<String, Object> meal = new LinkedHashMap<>(original);
            Map<String, Object> adjusted = e.getValue();
            for (String key : List.of("calories", "macros", "ingredients", "foods")) {
                if (adjusted.containsKey(key)) {
                    meal.put(key, adjusted.get(key));
                }
            }
            meal.put("adjusted", Map.of("date", date.toString(), "fromKcal", number(original.get("calories"))));
            meal.put("original", original);
            plan = planService.replaceMeal(profile, dayIndex(date), e.getKey(), meal).orElse(plan);
        }
        LOG.info(
            "plan_repair applied status={} slots={} planned_kcal={} adjusted_kcal={} target_kcal={}",
            proposal.status(),
            proposal.meals().size(),
            proposal.day().get("plannedKcal"),
            proposal.day().get("adjustedKcal"),
            proposal.day().get("targetKcal")
        );
        return plan == null ? Optional.empty() : Optional.of(new Applied(proposal, plan));
    }

    public record Applied(Proposal proposal, PlanDTO plan) {}

    /** Put the planned meals back for that day. Empty when no meal of that day was adjusted. */
    public Optional<PlanDTO> undo(UserProfile profile, LocalDate date) {
        PlanDTO plan = null;
        for (Map.Entry<String, Map<String, Object>> e : planService.currentMealsOfDay(profile, dayIndex(date)).entrySet()) {
            if (e.getValue().get("original") instanceof Map<?, ?> original) {
                plan = planService.replaceMeal(profile, dayIndex(date), e.getKey(), stringMap(original)).orElse(plan);
            }
        }
        if (plan != null) {
            LOG.info("plan_repair undone");
        }
        return Optional.ofNullable(plan);
    }

    /** The meal as planned: an adjusted meal's original, else the meal itself. */
    static Map<String, Object> basis(Map<String, Object> meal) {
        return meal.get("original") instanceof Map<?, ?> original ? stringMap(original) : meal;
    }

    static int dayIndex(LocalDate date) {
        return date.getDayOfWeek().getValue() % 7;
    }

    private static Map<String, Object> stringMap(Map<?, ?> map) {
        Map<String, Object> out = new LinkedHashMap<>();
        map.forEach((k, v) -> out.put(String.valueOf(k), v));
        return out;
    }

    private static double number(Object value) {
        return value instanceof Number n ? n.doubleValue() : 0;
    }
}
