package com.yxw1268.fyp.service;

import com.yxw1268.fyp.domain.UserProfile;
import com.yxw1268.fyp.repository.UserProfileRepository;
import com.yxw1268.fyp.service.billing.BillingService;
import com.yxw1268.fyp.service.billing.ProRequiredException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.server.ResponseStatusException;

/**
 * Ordering out: what to pick from a menu so the meal fits what is left of today.
 *
 * The meal service reads the menu (a model call); what is left for this meal is worked out here
 * from the plan, the log and today's training, and the dish is picked by a search, not a model.
 * So changing the meal of the day, or adding a second page of the menu, needs no model call.
 */
@Service
public class OrderService {

    private static final Logger LOG = LoggerFactory.getLogger(OrderService.class);

    /** Menus read per user per day: each one is several paid model calls. */
    static final int MAX_READS_PER_DAY = 20;
    static final int MAX_DISHES = 120;
    static final int MAX_TEXT = 3000;
    /** How far a meal may move from the planned one: never so little that it amounts to skipping it. */
    static final double LEAST = 0.6;
    static final double MOST = 1.5;
    /** When the plan has no meal in the slot: its usual share of the day. */
    private static final Map<String, Double> USUAL_SHARE = Map.of("breakfast", 0.25, "lunch", 0.35, "dinner", 0.3, "snack", 0.1);

    /**
     * What is left for one meal. status: "ok", "tight" (the day is all but used up, so this is the
     * least the meal should be, and the day will run over) or "no_plan" (no numbers).
     *
     * @param assumedEaten earlier planned meals that were not logged and are taken as eaten
     * @param keptFor later planned meals whose calories are kept for them
     */
    public record Budget(
        String status,
        LocalDate date,
        String slot,
        Integer kcal,
        Integer proteinG,
        Integer dayKcal,
        Integer eatenKcal,
        Integer keptKcal,
        List<String> assumedEaten,
        List<String> keptFor,
        boolean training
    ) {}

    private final FoodLogService foodLogService;
    private final PlanService planService;
    private final MlServiceClient mlServiceClient;
    private final BillingService billingService;
    private final UserProfileRepository userProfileRepository;
    private final int freeReadsPerDay;
    private final DailyCounter reads = new DailyCounter();

    public OrderService(
        FoodLogService foodLogService,
        PlanService planService,
        MlServiceClient mlServiceClient,
        BillingService billingService,
        UserProfileRepository userProfileRepository,
        @Value("${app.billing.free-menu-reads-per-day:1}") int freeReadsPerDay
    ) {
        this.foodLogService = foodLogService;
        this.planService = planService;
        this.mlServiceClient = mlServiceClient;
        this.billingService = billingService;
        this.userProfileRepository = userProfileRepository;
        this.freeReadsPerDay = freeReadsPerDay;
    }

    // ------------------------------------------------------------------ what is left

    public Budget budget(String login, LocalDate clientDate, String slot) {
        return budget(profile(login), FoodLogService.date(clientDate), slot(slot));
    }

    Budget budget(UserProfile profile, LocalDate date, String slot) {
        FoodLogService.Day day = foodLogService.day(profile, date);
        Map<String, Map<String, Object>> planned = planService.currentMealsOfDay(profile, PlanRepairService.dayIndex(date));
        if (day.target() == null) {
            return new Budget("no_plan", date, slot, null, null, null, null, null, List.of(), List.of(), day.training());
        }
        Set<String> logged = day.entries().stream().map(FoodLogService.Entry::slot).filter(s -> s != null).collect(Collectors.toSet());
        double eatenKcal = day.eaten().kcal();
        double eatenProtein = day.eaten().proteinG();
        double keptKcal = 0;
        double keptProtein = 0;
        List<String> assumed = new ArrayList<>();
        List<String> keptFor = new ArrayList<>();
        int at = PlanRepairService.ORDER.indexOf(slot);
        for (int i = 0; i < PlanRepairService.ORDER.size(); i++) {
            String other = PlanRepairService.ORDER.get(i);
            Map<String, Object> meal = planned.get(other);
            if (other.equals(slot) || meal == null || logged.contains(other)) {
                continue;
            }
            // the snack comes last in the list but can be eaten at any time, so it is always kept for
            if (i < at && !"snack".equals(other)) {
                assumed.add(other);
                eatenKcal += kcal(meal);
                eatenProtein += protein(meal);
            } else {
                keptFor.add(other);
                keptKcal += kcal(meal);
                keptProtein += protein(meal);
            }
        }
        Map<String, Object> own = planned.get(slot);
        double usual = USUAL_SHARE.get(slot);
        double usualKcal = own != null && kcal(own) > 0 ? kcal(own) : usual * day.target().kcal();
        double usualProtein = own != null && protein(own) > 0 ? protein(own) : usual * day.target().proteinG();
        // a second helping of a meal already logged need not be a meal in itself
        double least = logged.contains(slot) ? LEAST / 2 : LEAST;
        double roomKcal = day.target().kcal() - eatenKcal - keptKcal;
        double roomProtein = day.target().proteinG() - eatenProtein - keptProtein;
        double kcal = clamp(roomKcal, least * usualKcal, MOST * usualKcal);
        // and no more protein than a normal plate of that size can hold
        double protein = Math.min(clamp(roomProtein, least * usualProtein, MOST * usualProtein), kcal * 0.4 / 4);
        return new Budget(
            roomKcal < least * usualKcal ? "tight" : "ok",
            date,
            slot,
            (int) Math.round(kcal / 10) * 10,
            (int) Math.round(protein),
            day.target().kcal(),
            (int) Math.round(eatenKcal),
            (int) Math.round(keptKcal),
            assumed,
            keptFor,
            day.training()
        );
    }

    // ------------------------------------------------------------------ the menu

    /** The dishes on a menu. The photo is passed on to the meal service and not kept. */
    public Map<String, Object> read(String login, String image, String text) {
        AiConsent consent = AiConsent.require(profile(login));
        boolean hasImage = image != null && !image.isBlank();
        String words = text == null ? "" : text.strip();
        if (!hasImage && words.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A photo of the menu, its text or the kind of place is needed.");
        }
        if (hasImage && image.length() > FoodLogService.MAX_IMAGE_CHARS) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "The photo is too large.");
        }
        if (!billingService.isPro(login) && reads.used(login, "read") >= freeReadsPerDay) {
            throw new ProRequiredException(BillingService.ORDER);
        }
        if (!reads.allows(login, "asked", MAX_READS_PER_DAY)) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "That's the limit of menus for today.");
        }
        Map<String, Object> request = new LinkedHashMap<>();
        if (hasImage) {
            request.put("image", image);
        }
        if (!words.isEmpty()) {
            request.put("text", words.length() > MAX_TEXT ? words.substring(0, MAX_TEXT) : words);
        }
        Map<String, Object> menu = ask(() -> mlServiceClient.menuRead(consent, request, UUID.randomUUID().toString()));
        if (menu.get("dishes") instanceof List<?> dishes && !dishes.isEmpty()) {
            // a menu that could not be read does not use up the free one
            reads.allows(login, "read", MAX_READS_PER_DAY);
        }
        return menu;
    }

    /** The best orders from the dishes read, for what is left for this meal: {"budget", "picks", "others", "blocked", "allergies"}. */
    public Map<String, Object> choose(String login, LocalDate clientDate, String slot, List<Map<String, Object>> dishes) {
        UserProfile profile = profile(login);
        if (dishes == null || dishes.isEmpty() || dishes.size() > MAX_DISHES) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Between 1 and " + MAX_DISHES + " dishes are needed.");
        }
        Budget budget = budget(profile, FoodLogService.date(clientDate), slot(slot));
        if (budget.kcal() == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Create your plan first, so there is a target to order for.");
        }
        List<String> allergies = DietaryRestrictions.parseAllergies(profile.getAllergies()).stream().map(Enum::name).toList();
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("dishes", dishes);
        request.put("budget", Map.of("kcal", budget.kcal(), "proteinG", budget.proteinG()));
        request.put("allergies", allergies);
        request.put("dislikes", DietaryRestrictions.parseDislikes(profile.getFoodDislikes()));
        Map<String, Object> chosen = ask(() -> mlServiceClient.menuChoose(request));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("budget", budget);
        for (String key : List.of("picks", "others", "blocked")) {
            out.put(key, chosen.getOrDefault(key, List.of()));
        }
        out.put("allergies", allergies);
        return out;
    }

    private static Map<String, Object> ask(java.util.function.Supplier<Map<String, Object>> call) {
        try {
            return call.get();
        } catch (HttpClientErrorException e) {
            if (e.getStatusCode().value() == 422) {
                throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Couldn't read a menu from that. Try a closer photo, or type the dishes.");
            }
            LOG.warn("menu request rejected: {}", e.getStatusCode());
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The menu could not be used.");
        } catch (RuntimeException e) {
            LOG.warn("menu request failed: {}", e.getMessage());
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Reading menus is unavailable right now. Please try again.");
        }
    }

    // ------------------------------------------------------------------ helpers

    private UserProfile profile(String login) {
        return userProfileRepository
            .findOneByUserLogin(login)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "Finish setting up your profile first."));
    }

    private static String slot(String slot) {
        String s = slot == null ? "" : slot.strip().toLowerCase(java.util.Locale.ROOT);
        if (!FoodLogService.SLOTS.contains(s)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "slot must be breakfast, lunch, dinner or snack.");
        }
        return s;
    }

    private static double clamp(double value, double low, double high) {
        return Math.max(low, Math.min(high, value));
    }

    /** A meal as it stands in the plan, adjusted or not: that is what will be eaten. */
    private static double kcal(Map<String, Object> meal) {
        return meal.get("calories") instanceof Number n ? n.doubleValue() : 0;
    }

    private static double protein(Map<String, Object> meal) {
        return meal.get("macros") instanceof Map<?, ?> m && m.get("p") instanceof Number n ? n.doubleValue() : 0;
    }
}
