package com.yxw1268.fyp.web.rest;

import com.yxw1268.fyp.security.SecurityUtils;
import com.yxw1268.fyp.service.FoodLogService;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/**
 * Food logging: read a photo or a description into a draft, save the checked draft, log the
 * planned meal in one tap, and see or edit a day's log.
 */
@RestController
@RequestMapping("/api/food-log")
public class FoodLogResource {

    private final FoodLogService foodLogService;

    public FoodLogResource(FoodLogService foodLogService) {
        this.foodLogService = foodLogService;
    }

    /** image: base64 JPEG, not stored. */
    public record EstimateVM(String image, String text, String lang) {}

    public record SaveVM(LocalDate localDate, String slot, String source, String title, List<Map<String, Object>> items, Double fromTable) {}

    public record PlannedVM(LocalDate localDate, String slot) {}

    @PostMapping("/estimate")
    public Map<String, Object> estimate(@RequestBody EstimateVM body) {
        return foodLogService.estimate(login(), body.image(), body.text(), body.lang());
    }

    /** image: the photo that was read, sent again from the phone; not stored. */
    public record AlternativesVM(String image, String wrong, List<String> others) {}

    /** What a food in the photo may be instead, when the user says it was read wrong. */
    @PostMapping("/alternatives")
    public List<String> alternatives(@RequestBody AlternativesVM body) {
        return foodLogService.alternatives(login(), body.image(), body.wrong(), body.others());
    }

    /** The foods this user logs most. */
    @GetMapping("/foods")
    public List<FoodLogService.KnownFood> foods() {
        return foodLogService.foods(login());
    }

    @PostMapping
    public FoodLogService.Entry save(@RequestBody SaveVM body) {
        return foodLogService.save(login(), body.localDate(), body.slot(), body.source(), body.title(), body.items(), body.fromTable());
    }

    @PostMapping("/planned")
    public FoodLogService.Entry planned(@RequestBody PlannedVM body) {
        return foodLogService.logPlanned(login(), body.localDate(), body.slot());
    }

    public record DateVM(LocalDate localDate) {}

    /** Log by exception: log every planned meal of the day that has nothing logged yet, as planned. */
    @PostMapping("/planned/rest")
    public List<FoodLogService.Entry> plannedRest(@RequestBody DateVM body) {
        return foodLogService.logRestAsPlanned(login(), body.localDate());
    }

    /** The user skipped this meal: it no longer counts as eaten as planned. */
    @PostMapping("/skipped")
    public FoodLogService.Entry skipped(@RequestBody PlannedVM body) {
        return foodLogService.logSkipped(login(), body.localDate(), body.slot());
    }

    @GetMapping
    public FoodLogService.Day day(@RequestParam(name = "date", required = false) LocalDate date) {
        return foodLogService.day(login(), date);
    }

    /** Meals logged more than once, to log again without a photo. */
    @GetMapping("/usual")
    public List<FoodLogService.UsualMeal> usual() {
        return foodLogService.usual(login());
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable("id") Long id) {
        foodLogService.delete(login(), id);
        return ResponseEntity.noContent().build();
    }

    private static String login() {
        return SecurityUtils.getCurrentUserLogin().orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
    }
}
