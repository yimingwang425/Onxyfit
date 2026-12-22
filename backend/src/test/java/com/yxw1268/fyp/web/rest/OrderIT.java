package com.yxw1268.fyp.web.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yxw1268.fyp.IntegrationTest;
import com.yxw1268.fyp.domain.FoodLog;
import com.yxw1268.fyp.domain.Subscription;
import com.yxw1268.fyp.domain.User;
import com.yxw1268.fyp.domain.UserProfile;
import com.yxw1268.fyp.domain.enumeration.ActivityLevel;
import com.yxw1268.fyp.domain.enumeration.DietPref;
import com.yxw1268.fyp.domain.enumeration.Goal;
import com.yxw1268.fyp.domain.enumeration.MetabolicProfile;
import com.yxw1268.fyp.repository.FoodLogRepository;
import com.yxw1268.fyp.repository.PlanRepository;
import com.yxw1268.fyp.repository.SubscriptionRepository;
import com.yxw1268.fyp.repository.UserProfileRepository;
import com.yxw1268.fyp.repository.UserRepository;
import com.yxw1268.fyp.security.AuthoritiesConstants;
import com.yxw1268.fyp.service.MlServiceClient;
import com.yxw1268.fyp.service.UserService;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.apache.commons.lang3.RandomStringUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.client.HttpClientErrorException;

/** Ordering out: what is left for a meal, reading a menu, picking from it, and logging the pick. */
@AutoConfigureMockMvc
@IntegrationTest
class OrderIT {

    private static final LocalDate TODAY = LocalDate.now(ZoneOffset.UTC);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper om;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private UserProfileRepository userProfileRepository;

    @Autowired
    private PlanRepository planRepository;

    @Autowired
    private FoodLogRepository foodLogRepository;

    @Autowired
    private SubscriptionRepository subscriptionRepository;

    @Autowired
    private UserService userService;

    @MockBean
    private MlServiceClient mlServiceClient;

    private final List<String> createdLogins = new ArrayList<>();

    @AfterEach
    void cleanup() {
        for (String login : createdLogins) {
            userProfileRepository
                .findOneByUserLogin(login)
                .ifPresent(profile -> {
                    foodLogRepository.deleteAll(foodLogRepository.findAll().stream().filter(f -> f.getProfile().getId().equals(profile.getId())).toList());
                    planRepository.deleteAll(planRepository.findAll().stream().filter(p -> p.getProfile().getId().equals(profile.getId())).toList());
                    userProfileRepository.delete(profile);
                });
            userService.deleteUser(login);
        }
        createdLogins.clear();
    }

    private User newUser(boolean withPlan) throws Exception {
        String email = RandomStringUtils.randomAlphabetic(10).toLowerCase() + "@example.com";
        User u = new User();
        u.setLogin(email);
        u.setEmail(email);
        u.setFirstName("Sam");
        u.setPassword(RandomStringUtils.randomAlphanumeric(60));
        u.setActivated(true);
        u.setLangKey("en");
        u = userRepository.saveAndFlush(u);
        createdLogins.add(email);
        UserProfile profile = new UserProfile()
            .age(30)
            .heightCm(new BigDecimal(170))
            .weightKg(new BigDecimal(70))
            .activityLevel(ActivityLevel.MODERATE)
            .goal(Goal.MAINTAIN)
            .dietPref(DietPref.BALANCED)
            .metabolicProfile(MetabolicProfile.PROFILE_1)
            .createdAt(Instant.now());
        profile.setAiConsentAt(java.time.Instant.now());
        profile.setUser(u);
        userProfileRepository.saveAndFlush(profile);
        if (withPlan) {
            when(mlServiceClient.mealPlan(any(), any())).thenReturn(Map.of("weeklyMealPlan", week(), "status", "ok"));
            mockMvc.perform(post("/api/plans/generate").with(as(u))).andExpect(status().isOk());
        }
        return u;
    }

    private static Map<String, Object> week() {
        Map<String, Object> week = new HashMap<>();
        for (int day = 0; day < 7; day++) {
            Map<String, Object> lunch = Map.of(
                "name",
                "Rice Bowl " + day,
                "calories",
                650,
                "macros",
                Map.of("p", 40, "c", 80, "f", 15),
                "ingredients",
                List.of("rice"),
                "recipe",
                List.of("cook")
            );
            Map<String, Object> other = Map.of("name", "Oats", "calories", 400, "macros", Map.of("p", 20, "c", 60, "f", 10), "ingredients", List.of("oats"), "recipe", List.of("mix"));
            // a meal built from the food table: its foods carry their weights and numbers
            Map<String, Object> dinner = Map.of(
                "name",
                "Chicken and Rice",
                "calories",
                600,
                "macros",
                Map.of("p", 50, "c", 60, "f", 8),
                "ingredients",
                List.of("150 g chicken breast, skinless, boneless, raw", "280 g white rice, cooked"),
                "foods",
                List.of(
                    Map.of("food", "chicken breast, skinless, boneless, raw", "grams", 150, "kcal", 180, "proteinG", 33.6, "carbG", 0, "fatG", 3.9),
                    Map.of("food", "white rice, cooked", "grams", 280, "kcal", 364, "proteinG", 7.6, "carbG", 78.4, "fatG", 0.8)
                ),
                "recipe",
                List.of("cook")
            );
            week.put(String.valueOf(day), Map.of("breakfast", other, "lunch", lunch, "dinner", dinner, "snack", other));
        }
        return week;
    }

    private static RequestPostProcessor as(User u) {
        return user(u.getLogin()).authorities(() -> AuthoritiesConstants.USER);
    }

    private ResultActions send(User u, String path, Object body) throws Exception {
        return mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsBytes(body)).with(as(u)));
    }

    private JsonNode json(ResultActions result) throws Exception {
        return om.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private static Map<String, Object> item(String name, double grams, int kcal, double protein, String source) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("name", name);
        item.put("grams", grams);
        item.put("kcal", kcal);
        item.put("proteinG", protein);
        item.put("carbG", 10.0);
        item.put("fatG", 5.0);
        item.put("source", source);
        return item;
    }

    private static Map<String, Object> saveBody(Object... items) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("localDate", TODAY.toString());
        body.put("slot", "lunch");
        body.put("source", "PHOTO");
        body.put("items", List.of(items));
        body.put("fromTable", 0.9);
        return body;
    }

    private JsonNode budget(User u, String slot) throws Exception {
        return json(mockMvc.perform(get("/api/order/budget?date=" + TODAY + "&slot=" + slot).with(as(u))).andExpect(status().isOk()));
    }

    private void log(User u, String slot, int kcal, double protein) throws Exception {
        Map<String, Object> body = saveBody(item("Something", 200, kcal, protein, "table"));
        body.put("slot", slot);
        send(u, "/api/food-log", body).andExpect(status().isOk());
    }

    private static Map<String, Object> dish(String name) {
        return Map.of("name", name, "type", "main", "allergens", List.of(), "foods", List.of(item("rice", 200, 260, 5, "table")));
    }

    private Map<String, Object> choose(String slot) {
        return Map.of("localDate", TODAY.toString(), "slot", slot, "dishes", List.of(dish("Chicken rice")));
    }

    @Test
    void whatIsLeftKeepsTheLaterMealsAndTakesTheEarlierOnesAsEaten() throws Exception {
        User sam = newUser(true);
        // planned: breakfast 400, lunch 650, dinner 600, snack 400
        JsonNode lunch = budget(sam, "lunch");
        int day = lunch.get("dayKcal").asInt();
        assertThat(lunch.get("assumedEaten")).hasSize(1);
        assertThat(lunch.get("keptFor")).hasSize(2);
        assertThat(lunch.get("eatenKcal").asInt()).isEqualTo(400);
        assertThat(lunch.get("keptKcal").asInt()).isEqualTo(1000);
        double room = day - 1400;
        assertThat(lunch.get("kcal").asInt()).isEqualTo((int) Math.round(Math.max(390, Math.min(975, room)) / 10) * 10);
        assertThat(lunch.get("proteinG").asInt()).isPositive();

        // a big breakfast leaves less, but never so little that lunch is as good as skipped
        log(sam, "breakfast", 1900, 40);
        JsonNode after = budget(sam, "lunch");
        assertThat(after.get("assumedEaten")).isEmpty();
        assertThat(after.get("eatenKcal").asInt()).isEqualTo(1900);
        assertThat(after.get("kcal").asInt()).isEqualTo(390);
        assertThat(after.get("status").asText()).isEqualTo("tight");
    }

    @Test
    void withoutAPlanThereIsNoMadeUpBudget() throws Exception {
        User sam = newUser(false);
        assertThat(budget(sam, "lunch").get("status").asText()).isEqualTo("no_plan");
        assertThat(budget(sam, "lunch").get("kcal").isNull()).isTrue();
        send(sam, "/api/order/choose", choose("lunch")).andExpect(status().isConflict());
        verify(mlServiceClient, never()).menuChoose(any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void thePickIsMadeForTheUsersBudgetAndRestrictions() throws Exception {
        User sam = newUser(true);
        UserProfile profile = userProfileRepository.findOneByUserLogin(sam.getLogin()).orElseThrow();
        profile.setAllergies("PEANUT");
        profile.setFoodDislikes("香菜");
        userProfileRepository.saveAndFlush(profile);
        when(mlServiceClient.menuChoose(any())).thenReturn(Map.of("picks", List.of(Map.of("dish", 0)), "others", List.of(), "blocked", List.of()));

        JsonNode got = json(send(sam, "/api/order/choose", choose("dinner")).andExpect(status().isOk()));
        assertThat(got.get("picks").get(0).get("dish").asInt()).isZero();
        assertThat(got.get("allergies").get(0).asText()).isEqualTo("PEANUT");
        ArgumentCaptor<Map<String, Object>> request = ArgumentCaptor.forClass(Map.class);
        verify(mlServiceClient).menuChoose(request.capture());
        assertThat(request.getValue()).containsEntry("allergies", List.of("PEANUT")).containsEntry("dislikes", List.of("香菜"));
        assertThat(((Map<String, Object>) request.getValue().get("budget")).get("kcal")).isEqualTo(got.get("budget").get("kcal").asInt());
    }

    @Test
    void badRequestsAndAnAwayModelAreExplained() throws Exception {
        User sam = newUser(true);
        send(sam, "/api/order/read", Map.of("text", " ")).andExpect(status().isBadRequest());
        send(sam, "/api/order/choose", Map.of("slot", "brunch", "dishes", List.of(dish("x")))).andExpect(status().isBadRequest());
        send(sam, "/api/order/choose", Map.of("slot", "lunch", "dishes", List.of())).andExpect(status().isBadRequest());
        when(mlServiceClient.menuRead(any(), any(), anyString())).thenThrow(HttpClientErrorException.create(HttpStatus.UNPROCESSABLE_ENTITY, "x", null, null, null));
        send(sam, "/api/order/read", Map.of("text", "???")).andExpect(status().isUnprocessableEntity());
        doThrow(new IllegalStateException("down")).when(mlServiceClient).menuRead(any(), any(), anyString());
        send(sam, "/api/order/read", Map.of("text", "a noodle shop")).andExpect(status().isServiceUnavailable());
        mockMvc.perform(get("/api/order/budget?slot=lunch")).andExpect(status().isUnauthorized());
    }

    @Test
    void theFreePlanReadsOneMenuADayAndAFailedReadDoesNotCount() throws Exception {
        User sam = newUser(true);
        mockMvc.perform(get("/api/billing").with(as(sam))).andExpect(status().isOk());
        Subscription trial = subscriptionRepository.findOneByUserLogin(sam.getLogin()).orElseThrow();
        trial.setTrialEndsAt(Instant.now().minusSeconds(60));
        subscriptionRepository.saveAndFlush(trial);

        when(mlServiceClient.menuRead(any(), any(), anyString())).thenReturn(Map.of("isMenu", false, "dishes", List.of()));
        send(sam, "/api/order/read", Map.of("text", "hello")).andExpect(status().isOk());
        when(mlServiceClient.menuRead(any(), any(), anyString())).thenReturn(Map.of("isMenu", true, "dishes", List.of(dish("Chicken rice"))));
        send(sam, "/api/order/read", Map.of("text", "a noodle shop")).andExpect(status().isOk());
        send(sam, "/api/order/read", Map.of("text", "a noodle shop"))
            .andExpect(status().isPaymentRequired())
            .andExpect(jsonPath("$.feature").value("order"));
        // choosing again from the menu already read stays free
        when(mlServiceClient.menuChoose(any())).thenReturn(Map.of("picks", List.of()));
        send(sam, "/api/order/choose", choose("dinner")).andExpect(status().isOk());
    }

    @Test
    void thePickIsLoggedAsOrderedFromAMenu() throws Exception {
        User sam = newUser(true);
        Map<String, Object> body = saveBody(item("Rice", 100, 130, 3, "estimate"), item("Chicken", 150, 250, 40, "estimate"));
        body.put("source", FoodLog.MENU);
        body.put("title", "Chicken rice, half the rice");
        JsonNode saved = json(send(sam, "/api/food-log", body).andExpect(status().isOk()));
        assertThat(saved.get("source").asText()).isEqualTo("MENU");
        assertThat(saved.get("title").asText()).isEqualTo("Chicken rice, half the rice");
        // and the rest of the day sees it
        assertThat(budget(sam, "dinner").get("eatenKcal").asInt()).isEqualTo(380 + 400);
        body.put("source", "COACH");
        send(sam, "/api/food-log", body).andExpect(status().isBadRequest());
    }
}
