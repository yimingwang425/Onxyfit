package com.yxw1268.fyp.web.rest;

import com.yxw1268.fyp.security.SecurityUtils;
import com.yxw1268.fyp.service.OrderService;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/**
 * Ordering out: what is left for a meal, reading a menu, and picking from it. The pick is logged
 * through the food log, like any other meal.
 */
@RestController
@RequestMapping("/api/order")
public class OrderResource {

    private final OrderService orderService;

    public OrderResource(OrderService orderService) {
        this.orderService = orderService;
    }

    /** image: base64 JPEG, not stored. text: a pasted menu, or the kind of place. */
    public record ReadVM(String image, String text) {}

    public record ChooseVM(LocalDate localDate, String slot, List<Map<String, Object>> dishes) {}

    @GetMapping("/budget")
    public OrderService.Budget budget(@RequestParam(name = "date", required = false) LocalDate date, @RequestParam("slot") String slot) {
        return orderService.budget(login(), date, slot);
    }

    @PostMapping("/read")
    public Map<String, Object> read(@RequestBody ReadVM body) {
        return orderService.read(login(), body.image(), body.text());
    }

    @PostMapping("/choose")
    public Map<String, Object> choose(@RequestBody ChooseVM body) {
        return orderService.choose(login(), body.localDate(), body.slot(), body.dishes());
    }

    private static String login() {
        return SecurityUtils.getCurrentUserLogin().orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
    }
}
