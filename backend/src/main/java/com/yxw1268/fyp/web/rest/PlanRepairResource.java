package com.yxw1268.fyp.web.rest;

import com.yxw1268.fyp.domain.UserProfile;
import com.yxw1268.fyp.repository.UserProfileRepository;
import com.yxw1268.fyp.security.SecurityUtils;
import com.yxw1268.fyp.service.billing.BillingService;
import com.yxw1268.fyp.service.FoodLogService;
import com.yxw1268.fyp.service.PlanRepairService;
import com.yxw1268.fyp.service.dto.PlanDTO;
import java.time.LocalDate;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/**
 * Plan repair: see how the rest of a day would change after it went off plan, apply that, or put
 * the planned meals back.
 */
@RestController
@RequestMapping("/api/plan-repair")
public class PlanRepairResource {

    private final PlanRepairService planRepairService;
    private final UserProfileRepository userProfileRepository;
    private final BillingService billingService;

    public PlanRepairResource(PlanRepairService planRepairService, UserProfileRepository userProfileRepository, BillingService billingService) {
        this.planRepairService = planRepairService;
        this.billingService = billingService;
        this.userProfileRepository = userProfileRepository;
    }

    public record DateVM(LocalDate localDate) {}

    public record AppliedVM(PlanRepairService.Proposal proposal, PlanDTO plan) {}

    @GetMapping
    public PlanRepairService.Proposal preview(@RequestParam(name = "date", required = false) LocalDate date) {
        return planRepairService.preview(profile(), FoodLogService.date(date));
    }

    @PostMapping("/apply")
    public AppliedVM apply(@RequestBody DateVM body) {
        // the preview is free: seeing what would change is how the free plan learns what Pro does
        UserProfile profile = profile();
        billingService.requirePro(profile.getUser().getLogin(), BillingService.REPAIR);
        return planRepairService
            .apply(profile, FoodLogService.date(body.localDate()))
            .map(a -> new AppliedVM(a.proposal(), a.plan()))
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "Today is already on track, so nothing was changed."));
    }

    @PostMapping("/undo")
    public PlanDTO undo(@RequestBody DateVM body) {
        return planRepairService
            .undo(profile(), FoodLogService.date(body.localDate()))
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No meal of that day was adjusted."));
    }

    private UserProfile profile() {
        String login = SecurityUtils.getCurrentUserLogin().orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        return userProfileRepository
            .findOneByUserLogin(login)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "Finish setting up your profile first."));
    }
}
