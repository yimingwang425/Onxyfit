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
import com.yxw1268.fyp.domain.User;
import com.yxw1268.fyp.domain.UserProfile;
import com.yxw1268.fyp.domain.enumeration.ActivityLevel;
import com.yxw1268.fyp.domain.enumeration.DietPref;
import com.yxw1268.fyp.domain.enumeration.Goal;
import com.yxw1268.fyp.domain.enumeration.MetabolicProfile;
import com.yxw1268.fyp.repository.FoodLogRepository;
import com.yxw1268.fyp.repository.PlanRepository;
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

/** Food logging: drafts from photos and words, saving, the planned meal in one tap, and a day's totals. */
@AutoConfigureMockMvc
@IntegrationTest
class FoodLogIT {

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
        return om.readTree(result.andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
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

    @Test
    @SuppressWarnings("unchecked")
    void aPhotoBecomesADraftAndNothingIsSavedUntilTheUserSavesIt() throws Exception {
        User sam = newUser(false);
        Map<String, Object> draft = new LinkedHashMap<>();
        draft.put("isFood", true);
        draft.put("items", List.of(item("Rice", 200, 260, 5.4, "table")));
        draft.put("totals", Map.of("kcal", 260));
        draft.put("traceId", "t-1");
        when(mlServiceClient.foodEstimate(any(), any(), anyString())).thenReturn(draft);

        JsonNode got = json(send(sam, "/api/food-log/estimate", Map.of("image", "/9j/AAAA", "lang", "zh")).andExpect(status().isOk()));
        assertThat(got.get("items").get(0).get("name").asText()).isEqualTo("Rice");
        ArgumentCaptor<Map<String, Object>> request = ArgumentCaptor.forClass(Map.class);
        verify(mlServiceClient).foodEstimate(any(), request.capture(), anyString());
        assertThat(request.getValue()).containsEntry("image", "/9j/AAAA").containsEntry("lang", "zh");
        assertThat(foodLogRepository.findAll().stream().filter(f -> f.getProfile().getUser().getLogin().equals(sam.getLogin()))).isEmpty();
    }

    @Test
    void anEstimateNeedsAPhotoOrWordsAndExplainsFailures() throws Exception {
        User sam = newUser(false);
        send(sam, "/api/food-log/estimate", Map.of("text", "  ")).andExpect(status().isBadRequest());
        verify(mlServiceClient, never()).foodEstimate(any(), any(), anyString());

        when(mlServiceClient.foodEstimate(any(), any(), anyString())).thenThrow(HttpClientErrorException.create(HttpStatus.UNPROCESSABLE_ENTITY, "x", null, null, null));
        send(sam, "/api/food-log/estimate", Map.of("text", "the usual"))
            .andExpect(status().isUnprocessableEntity())
            // the app shows this to the user as it is
            .andExpect(jsonPath("$.detail").value("Couldn't read a meal from that. Try another photo or describe it."));

        doThrow(new IllegalStateException("down")).when(mlServiceClient).foodEstimate(any(), any(), anyString());
        send(sam, "/api/food-log/estimate", Map.of("text", "an apple")).andExpect(status().isServiceUnavailable());
    }

    @Test
    void savedEntriesAddUpAgainstTheDaysTarget() throws Exception {
        User sam = newUser(true);
        JsonNode saved = json(
            send(sam, "/api/food-log", saveBody(item("Chicken", 150, 248, 46.5, "table"), item("Rice", 200, 260, 5.4, "table"))).andExpect(status().isOk())
        );
        assertThat(saved.get("kcal").asInt()).isEqualTo(508);
        assertThat(saved.get("title").asText()).isEqualTo("Chicken, Rice");
        send(sam, "/api/food-log", saveBody(item("Apple", 180, 94, 0.5, "table"))).andExpect(status().isOk());

        JsonNode day = json(mockMvc.perform(get("/api/food-log?date=" + TODAY).with(as(sam))).andExpect(status().isOk()));
        assertThat(day.get("entries")).hasSize(2);
        assertThat(day.get("eaten").get("kcal").asInt()).isEqualTo(602);
        assertThat(day.get("eaten").get("proteinG").asDouble()).isEqualTo(52.4);
        assertThat(day.get("target").get("kcal").asInt()).isPositive();
    }

    @Test
    void thePlannedMealIsLoggedWithThePlansOwnNumbers() throws Exception {
        User sam = newUser(true);
        JsonNode entry = json(send(sam, "/api/food-log/planned", Map.of("localDate", TODAY.toString(), "slot", "lunch")).andExpect(status().isOk()));
        assertThat(entry.get("source").asText()).isEqualTo(FoodLog.PLAN);
        assertThat(entry.get("kcal").asInt()).isEqualTo(650);
        assertThat(entry.get("proteinG").asDouble()).isEqualTo(40.0);
        assertThat(entry.get("title").asText()).startsWith("Rice Bowl");
        JsonNode dinner = json(send(sam, "/api/food-log/planned", Map.of("localDate", TODAY.toString(), "slot", "dinner")).andExpect(status().isOk()));
        assertThat(dinner.get("items")).hasSize(2);
        assertThat(dinner.get("items").get(1).get("grams").asDouble()).isEqualTo(280.0);
        assertThat(dinner.get("kcal").asInt()).isEqualTo(180 + 364);
        send(newUser(false), "/api/food-log/planned", Map.of("localDate", TODAY.toString(), "slot", "lunch")).andExpect(status().isNotFound());
        send(sam, "/api/food-log/planned", Map.of("localDate", TODAY.toString(), "slot", "brunch")).andExpect(status().isBadRequest());
    }

    @Test
    void badEntriesAreRefused() throws Exception {
        User sam = newUser(false);
        send(sam, "/api/food-log", saveBody()).andExpect(status().isBadRequest());
        send(sam, "/api/food-log", saveBody(item("", 100, 100, 1, "table"))).andExpect(status().isBadRequest());
        send(sam, "/api/food-log", saveBody(item("Rice", 5000, 100, 1, "table"))).andExpect(status().isBadRequest());
        send(sam, "/api/food-log", saveBody(item("Rice", 100, 99999, 1, "table"))).andExpect(status().isBadRequest());
        Map<String, Object> wrongSource = saveBody(item("Rice", 100, 130, 2.7, "table"));
        wrongSource.put("source", "PLAN");
        send(sam, "/api/food-log", wrongSource).andExpect(status().isBadRequest());
        Map<String, Object> longAgo = saveBody(item("Rice", 100, 130, 2.7, "table"));
        longAgo.put("localDate", TODAY.minusDays(30).toString());
        send(sam, "/api/food-log", longAgo).andExpect(status().isBadRequest());
        Map<String, Object> badSlot = saveBody(item("Rice", 100, 130, 2.7, "table"));
        badSlot.put("slot", "brunch");
        send(sam, "/api/food-log", badSlot).andExpect(status().isBadRequest());
    }

    private static Map<String, Object> read(String name, String match, double model, double shown, double saved) {
        Map<String, Object> item = item(name, saved, (int) (saved * 1.3), 5, "table");
        item.put("match", match);
        item.put("modelGrams", model);
        item.put("estimatedGrams", shown);
        return item;
    }

    @Test
    @SuppressWarnings("unchecked")
    void theNextPhotoIsReadWithTheUsersOwnCorrections() throws Exception {
        User sam = newUser(false);
        User other = newUser(false);
        when(mlServiceClient.foodEstimate(any(), any(), anyString())).thenReturn(Map.of("isFood", false));
        send(sam, "/api/food-log", saveBody(read("米饭", "white rice", 100, 100, 200), read("Tofu", null, 80, 80, 80))).andExpect(status().isOk());
        send(sam, "/api/food-log", saveBody(read("Rice", "white rice", 110, 150, 150))).andExpect(status().isOk());
        // described in words: its weights say nothing about reading photos
        Map<String, Object> words = saveBody(read("Rice", "white rice", 300, 300, 100));
        words.put("source", "TEXT");
        send(sam, "/api/food-log", words).andExpect(status().isOk());

        send(sam, "/api/food-log/estimate", Map.of("image", "/9j/AAAA")).andExpect(status().isOk());
        send(sam, "/api/food-log/estimate", Map.of("text", "rice")).andExpect(status().isOk());
        send(other, "/api/food-log/estimate", Map.of("image", "/9j/AAAA")).andExpect(status().isOk());
        ArgumentCaptor<Map<String, Object>> request = ArgumentCaptor.forClass(Map.class);
        verify(mlServiceClient, org.mockito.Mockito.times(3)).foodEstimate(any(), request.capture(), anyString());
        assertThat((List<Map<String, Object>>) request.getAllValues().get(0).get("portions")).containsExactly(
            Map.of("food", "white rice", "modelGrams", 100.0, "grams", 200.0, "corrected", true),
            Map.of("food", "tofu", "modelGrams", 80.0, "grams", 80.0, "corrected", false),
            Map.of("food", "white rice", "modelGrams", 110.0, "grams", 150.0, "corrected", false)
        );
        assertThat(request.getAllValues().get(1)).doesNotContainKey("portions");
        assertThat(request.getAllValues().get(2)).doesNotContainKey("portions");
    }

    @Test
    void aMealLoggedTwiceCanBeLoggedAgainWithoutAPhoto() throws Exception {
        User sam = newUser(false);
        send(sam, "/api/food-log", saveBody(read("Rice", "white rice", 100, 100, 200), read("Tofu", "tofu", 80, 80, 80))).andExpect(status().isOk());
        send(sam, "/api/food-log", saveBody(read("Apple", "apple", 150, 150, 150))).andExpect(status().isOk());
        assertThat(json(mockMvc.perform(get("/api/food-log/usual").with(as(sam))).andExpect(status().isOk()))).isEmpty();

        // the same foods in another order, language and weight
        send(sam, "/api/food-log", saveBody(read("豆腐", "tofu", 90, 90, 100), read("米饭", "white rice", 100, 180, 180))).andExpect(status().isOk());
        JsonNode usual = json(mockMvc.perform(get("/api/food-log/usual").with(as(sam))).andExpect(status().isOk()));
        assertThat(usual).hasSize(1);
        JsonNode meal = usual.get(0);
        assertThat(meal.get("times").asInt()).isEqualTo(2);
        assertThat(meal.get("slot").asText()).isEqualTo("lunch");
        assertThat(meal.get("items").get(1).get("grams").asDouble()).isEqualTo(180.0);
        assertThat(meal.get("items").get(1).has("modelGrams")).isFalse();

        Map<String, Object> again = saveBody(read("豆腐", "tofu", 90, 100, 100), read("米饭", "white rice", 100, 180, 180));
        again.put("source", "USUAL");
        JsonNode saved = json(send(sam, "/api/food-log", again).andExpect(status().isOk()));
        assertThat(saved.get("source").asText()).isEqualTo("USUAL");
        assertThat(saved.get("items").get(0).has("modelGrams")).isFalse();
        assertThat(json(mockMvc.perform(get("/api/food-log/usual").with(as(sam)))).get(0).get("times").asInt()).isEqualTo(3);
        assertThat(json(mockMvc.perform(get("/api/food-log/usual").with(as(newUser(false)))))).isEmpty();
    }

    private static Map<String, Object> swapped(String readAs, String name, String match, double grams, int kcal) {
        Map<String, Object> item = item(name, grams, kcal, 10, "table");
        item.put("match", match);
        item.put("readAs", readAs);
        item.put("modelGrams", grams);
        item.put("estimatedGrams", grams);
        return item;
    }

    @Test
    void aFoodTheUserReplacedIsOfferedWhenItIsReadThatWayAgain() throws Exception {
        User sam = newUser(false);
        when(mlServiceClient.foodEstimate(any(), any(), anyString())).thenReturn(
            Map.of("isFood", true, "items", List.of(Map.of("name", "炒蛋", "match", "scrambled eggs", "grams", 120), Map.of("name", "Toast", "match", "toast", "grams", 40)))
        );
        send(sam, "/api/food-log", saveBody(swapped("Scrambled eggs", "Egg whites", "egg whites", 200, 104))).andExpect(status().isOk());

        JsonNode items = json(send(sam, "/api/food-log/estimate", Map.of("image", "/9j/AAAA")).andExpect(status().isOk())).get("items");
        assertThat(items.get(0).get("name").asText()).isEqualTo("炒蛋");
        assertThat(items.get(0).get("swap").get("match").asText()).isEqualTo("egg whites");
        assertThat(items.get(0).get("swap").get("kcal").asDouble()).isEqualTo(52.0);
        assertThat(items.get(1).has("swap")).isFalse();
        // only for reading photos, and only for this user
        assertThat(json(send(sam, "/api/food-log/estimate", Map.of("text", "eggs"))).get("items").get(0).has("swap")).isFalse();
        assertThat(json(send(newUser(false), "/api/food-log/estimate", Map.of("image", "/9j/AAAA"))).get("items").get(0).has("swap")).isFalse();
        // the replaced food's weight is not learned from
        ArgumentCaptor<Map<String, Object>> request = ArgumentCaptor.forClass(Map.class);
        verify(mlServiceClient, org.mockito.Mockito.times(3)).foodEstimate(any(), request.capture(), anyString());
        assertThat(request.getAllValues().get(0)).doesNotContainKey("portions");

        // read right five times since: no longer offered
        for (int i = 0; i < 5; i++) {
            send(sam, "/api/food-log", saveBody(read("Scrambled eggs", "scrambled eggs", 100, 100, 100))).andExpect(status().isOk());
        }
        assertThat(json(send(sam, "/api/food-log/estimate", Map.of("image", "/9j/AAAA"))).get("items").get(0).has("swap")).isFalse();
    }

    @Test
    void theFoodsLoggedMostComeFirstWithTheirNumbersPer100Grams() throws Exception {
        User sam = newUser(false);
        send(sam, "/api/food-log", saveBody(read("Apple", "apple", 150, 150, 150), read("Rice", "white rice", 100, 100, 100))).andExpect(status().isOk());
        send(sam, "/api/food-log", saveBody(read("米饭", "white rice", 200, 200, 200))).andExpect(status().isOk());
        JsonNode foods = json(mockMvc.perform(get("/api/food-log/foods").with(as(sam))).andExpect(status().isOk()));
        assertThat(foods.findValuesAsText("match")).containsExactly("white rice", "apple");
        assertThat(foods.get(0).get("name").asText()).isEqualTo("米饭");
        assertThat(foods.get(0).get("grams").asDouble()).isEqualTo(200.0);
        assertThat(foods.get(0).get("kcal").asDouble()).isEqualTo(130.0);
        assertThat(foods.get(0).get("times").asInt()).isEqualTo(2);
    }

    @Test
    void anotherLookAtThePhotoIsAHelpNotACondition() throws Exception {
        User sam = newUser(false);
        Map<String, Object> body = Map.of("image", "/9j/AAAA", "wrong", "scrambled eggs", "others", List.of("toast"));
        when(mlServiceClient.foodAlternatives(any(), any(), anyString())).thenReturn(Map.of("foods", List.of("egg whites", "tofu")));
        assertThat(json(send(sam, "/api/food-log/alternatives", body).andExpect(status().isOk())).get(0).asText()).isEqualTo("egg whites");
        when(mlServiceClient.foodAlternatives(any(), any(), anyString())).thenThrow(new IllegalStateException("down"));
        assertThat(json(send(sam, "/api/food-log/alternatives", body).andExpect(status().isOk()))).isEmpty();
        send(sam, "/api/food-log/alternatives", Map.of("wrong", "eggs")).andExpect(status().isBadRequest());

        UserProfile profile = userProfileRepository.findOneByUserLogin(sam.getLogin()).orElseThrow();
        profile.setAiConsentAt(null);
        userProfileRepository.saveAndFlush(profile);
        send(sam, "/api/food-log/alternatives", body).andExpect(status().isForbidden());
    }

    @Test
    void theLongestEntryStillFits() throws Exception {
        User sam = newUser(false);
        Object[] items = new Object[12];
        for (int i = 0; i < 12; i++) {
            Map<String, Object> item = read("\"".repeat(60), "\"n".repeat(60), 1999.9, 1500, 1999.9);
            item.put("kcal", 5000);
            item.put("source", "estimate");
            if (i % 2 == 0) {
                item.put("readAs", "\\".repeat(70));
            }
            items[i] = item;
        }
        send(sam, "/api/food-log", saveBody(items)).andExpect(status().isOk());
    }

    @Test
    void onlyTheOwnerCanDeleteAnEntry() throws Exception {
        User sam = newUser(false);
        User other = newUser(false);
        long id = json(send(sam, "/api/food-log", saveBody(item("Rice", 100, 130, 2.7, "table")))).get("id").asLong();
        mockMvc.perform(delete("/api/food-log/" + id).with(as(other))).andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/food-log/" + id).with(as(sam))).andExpect(status().isNoContent());
        assertThat(foodLogRepository.findById(id)).isEmpty();
    }

    @Test
    void theRestOfTheDayIsLoggedAsPlannedInOneTap() throws Exception {
        User sam = newUser(true);
        send(sam, "/api/food-log", saveBody(item("Burger", 300, 900, 40, "table"))).andExpect(status().isOk());
        JsonNode added = json(send(sam, "/api/food-log/planned/rest", Map.of("localDate", TODAY.toString())).andExpect(status().isOk()));
        assertThat(added).hasSize(3);
        assertThat(added.findValuesAsText("slot")).containsExactly("breakfast", "dinner", "snack");
        assertThat(json(send(sam, "/api/food-log/planned/rest", Map.of("localDate", TODAY.toString())))).isEmpty();
        JsonNode day = json(mockMvc.perform(get("/api/food-log?date=" + TODAY).with(as(sam))));
        assertThat(day.get("eaten").get("kcal").asInt()).isEqualTo(900 + 400 + 544 + 400);
    }

    @Test
    @SuppressWarnings("unchecked")
    void aDayOffPlanIsRepairedAndCanBePutBack() throws Exception {
        User sam = newUser(true);
        // a big lunch; breakfast was not logged, so it counts as eaten as planned
        send(sam, "/api/food-log", saveBody(item("Burger", 300, 1100, 45, "table"))).andExpect(status().isOk());
        Map<String, Object> lighterDinner = new LinkedHashMap<>();
        lighterDinner.put("name", "Chicken and Rice");
        lighterDinner.put("calories", 430);
        lighterDinner.put("macros", Map.of("p", 47, "c", 40, "f", 6));
        lighterDinner.put("ingredients", List.of("150 g chicken breast, skinless, boneless, raw", "195 g white rice, cooked"));
        lighterDinner.put("foods", List.of(Map.of("food", "white rice, cooked", "grams", 195)));
        lighterDinner.put("before", 544);
        when(mlServiceClient.rebalance(any())).thenReturn(
            Map.of("status", "adjusted", "meals", Map.of("dinner", lighterDinner), "day", Map.of("targetKcal", 2000, "adjustedKcal", 1990))
        );

        JsonNode preview = json(mockMvc.perform(get("/api/plan-repair?date=" + TODAY).with(as(sam))).andExpect(status().isOk()));
        assertThat(preview.get("status").asText()).isEqualTo("adjusted");
        assertThat(preview.get("assumedEaten").get(0).asText()).isEqualTo("breakfast");
        assertThat(preview.get("meals").get("dinner").get("calories").asInt()).isEqualTo(430);
        ArgumentCaptor<Map<String, Object>> request = ArgumentCaptor.forClass(Map.class);
        verify(mlServiceClient).rebalance(request.capture());
        assertThat(((Map<String, Object>) request.getValue().get("meals")).keySet()).containsExactly("dinner", "snack");
        assertThat(((Number) request.getValue().get("eatenKcal")).doubleValue()).isEqualTo(1100 + 400);

        send(sam, "/api/plan-repair/apply", Map.of("localDate", TODAY.toString())).andExpect(status().isOk());
        Map<String, Object> dinner = todaysMeal(sam, "dinner");
        assertThat(dinner.get("calories")).isEqualTo(430);
        assertThat(dinner.get("name")).isEqualTo("Chicken and Rice");
        assertThat(((Map<String, Object>) dinner.get("original")).get("calories")).isEqualTo(600);
        assertThat(((Map<String, Object>) dinner.get("adjusted")).get("date")).isEqualTo(TODAY.toString());

        send(sam, "/api/plan-repair/undo", Map.of("localDate", TODAY.toString())).andExpect(status().isOk());
        Map<String, Object> back = todaysMeal(sam, "dinner");
        assertThat(back.get("calories")).isEqualTo(600);
        assertThat(back).doesNotContainKey("original");
        send(sam, "/api/plan-repair/undo", Map.of("localDate", TODAY.toString())).andExpect(status().isNotFound());

        when(mlServiceClient.rebalance(any())).thenReturn(Map.of("status", "on_track", "meals", Map.of(), "day", Map.of()));
        send(sam, "/api/plan-repair/apply", Map.of("localDate", TODAY.toString())).andExpect(status().isConflict());
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> todaysMeal(User u, String slot) throws Exception {
        long profileId = userProfileRepository.findOneByUserLogin(u.getLogin()).orElseThrow().getId();
        String json = planRepository.findFirstByProfileIdOrderByCreatedAtDesc(profileId).orElseThrow().getMealPlanJson();
        Map<String, Object> week = om.readValue(json, Map.class);
        return (Map<String, Object>) ((Map<String, Object>) week.get(String.valueOf(TODAY.getDayOfWeek().getValue() % 7))).get(slot);
    }
}
