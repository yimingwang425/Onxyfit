package com.yxw1268.fyp.web.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yxw1268.fyp.IntegrationTest;
import com.yxw1268.fyp.domain.AiFeedback;
import com.yxw1268.fyp.domain.CoachMessage;
import com.yxw1268.fyp.domain.CoachNote;
import com.yxw1268.fyp.domain.ProgressLog;
import com.yxw1268.fyp.domain.User;
import com.yxw1268.fyp.domain.UserProfile;
import com.yxw1268.fyp.domain.enumeration.ActivityLevel;
import com.yxw1268.fyp.domain.enumeration.AiFeature;
import com.yxw1268.fyp.domain.enumeration.AiSignal;
import com.yxw1268.fyp.domain.enumeration.DietPref;
import com.yxw1268.fyp.domain.enumeration.Goal;
import com.yxw1268.fyp.domain.enumeration.MetabolicProfile;
import com.yxw1268.fyp.repository.AiFeedbackRepository;
import com.yxw1268.fyp.repository.CoachActionRepository;
import com.yxw1268.fyp.repository.CoachMessageRepository;
import com.yxw1268.fyp.repository.CoachNoteRepository;
import com.yxw1268.fyp.repository.PlanRepository;
import com.yxw1268.fyp.repository.ProgressLogRepository;
import com.yxw1268.fyp.repository.UserProfileRepository;
import com.yxw1268.fyp.repository.UserRepository;
import com.yxw1268.fyp.security.AuthoritiesConstants;
import com.yxw1268.fyp.service.MlServiceClient;
import com.yxw1268.fyp.service.UserService;
import com.yxw1268.fyp.service.TrainingService;
import com.yxw1268.fyp.service.plan.Lang;
import com.yxw1268.fyp.service.coach.CoachService;
import com.yxw1268.fyp.domain.FoodLog;
import com.yxw1268.fyp.repository.FoodLogRepository;
import com.yxw1268.fyp.service.coach.CoachTools;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.apache.commons.lang3.RandomStringUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The coach, with the meal service's model replaced by scripted steps: what each tool does, which
 * changes apply at once and which wait for the user, undo, limits, and the contract with the evals.
 */
@AutoConfigureMockMvc
@IntegrationTest
class CoachIT {

    private static final LocalDate TODAY = LocalDate.now(ZoneOffset.UTC);

    @Autowired
    private ObjectMapper om;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private UserService userService;

    @Autowired
    private UserProfileRepository userProfileRepository;

    @Autowired
    private PlanRepository planRepository;

    @Autowired
    private ProgressLogRepository progressLogRepository;

    @Autowired
    private AiFeedbackRepository aiFeedbackRepository;

    @Autowired
    private CoachMessageRepository messageRepository;

    @Autowired
    private CoachActionRepository actionRepository;

    @Autowired
    private CoachNoteRepository noteRepository;

    @Autowired
    private CoachService coachService;

    @Autowired
    private CoachTools coachTools;

    @Autowired
    private TrainingService trainingService;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @MockBean
    private MlServiceClient mlServiceClient;

    @Autowired
    private FoodLogRepository foodLogRepository;

    private final List<String> createdLogins = new ArrayList<>();

    @AfterEach
    void cleanup() {
        for (String login : createdLogins) {
            userProfileRepository
                .findOneByUserLogin(login)
                .ifPresent(profile -> {
                    transactionTemplate.executeWithoutResult(s -> {
                        coachService.deleteAllOf(profile.getId());
                        foodLogRepository.deleteAllByProfileId(profile.getId());
                    });
                    aiFeedbackRepository.deleteAll(aiFeedbackRepository.findAll().stream().filter(f -> f.getProfile().getId().equals(profile.getId())).toList());
                    progressLogRepository.deleteAll(progressLogRepository.findAll().stream().filter(l -> l.getProfile().getId().equals(profile.getId())).toList());
                    planRepository.deleteAll(planRepository.findAll().stream().filter(p -> p.getProfile().getId().equals(profile.getId())).toList());
                    userProfileRepository.delete(profile);
                });
            userService.deleteUser(login);
        }
        createdLogins.clear();
    }

    // ---------------------------------------------------------------- helpers

    /** A user called Alex, 80 kg, allergic to peanuts, with a plan and meals. */
    private User userWithPlan() throws Exception {
        String email = RandomStringUtils.randomAlphabetic(10).toLowerCase() + "@example.com";
        User u = new User();
        u.setLogin(email);
        u.setEmail(email);
        u.setFirstName("Alex");
        u.setPassword(RandomStringUtils.randomAlphanumeric(60));
        u.setActivated(true);
        u.setLangKey("en");
        u = userRepository.saveAndFlush(u);
        createdLogins.add(email);

        UserProfile profile = new UserProfile()
            .age(30)
            .heightCm(new BigDecimal(178))
            .weightKg(new BigDecimal(80))
            .activityLevel(ActivityLevel.MODERATE)
            .goal(Goal.LOSE)
            .dietPref(DietPref.BALANCED)
            .metabolicProfile(MetabolicProfile.PROFILE_1)
            .createdAt(Instant.now());
        profile.setAiConsentAt(java.time.Instant.now());
        profile.setUser(u);
        profile.setAllergies("PEANUT");
        profile.setFoodDislikes("mushrooms");
        userProfileRepository.saveAndFlush(profile);

        when(mlServiceClient.mealPlan(any(), any())).thenReturn(Map.of("weeklyMealPlan", week(), "status", "ok"));
        mockMvc.perform(post("/api/plans/generate").with(as(u))).andExpect(status().isOk());
        return u;
    }

    private static Map<String, Object> meal(String name, int calories) {
        return Map.of("name", name, "calories", calories, "macros", Map.of("p", 40, "c", 60, "f", 20), "ingredients", List.of("1 thing"), "recipe", List.of("Make it"));
    }

    private static Map<String, Object> week() {
        Map<String, Object> week = new HashMap<>();
        for (int day = 0; day < 7; day++) {
            week.put(
                String.valueOf(day),
                Map.of("breakfast", meal("Oats " + day, 500), "lunch", meal("Rice Bowl " + day, 650), "dinner", meal("Salmon " + day, 700), "snack", meal("Yogurt " + day, 300))
            );
        }
        return week;
    }

    private static RequestPostProcessor as(User u) {
        return user(u.getLogin()).authorities(() -> AuthoritiesConstants.USER);
    }

    private UserProfile profileOf(User u) {
        return userProfileRepository.findOneByUserLogin(u.getLogin()).orElseThrow();
    }

    private static Map<String, Object> calls(Object... nameArgPairs) {
        List<Map<String, Object>> calls = new ArrayList<>();
        for (int i = 0; i < nameArgPairs.length; i += 2) {
            calls.add(Map.of("id", "c" + i, "name", nameArgPairs[i], "arguments", nameArgPairs[i + 1]));
        }
        return Map.of("type", "tool_calls", "calls", calls, "lang", "en");
    }

    private static Map<String, Object> reply(String kind, String text) {
        return Map.of("type", "reply", "kind", kind, "text", text, "suggestions", List.of("What's next?"), "grounded", true, "lang", "en");
    }

    @SafeVarargs
    private void model(Map<String, Object> first, Map<String, Object>... rest) {
        when(mlServiceClient.coachStep(any(), any(), anyString())).thenReturn(first, rest);
    }

    private JsonNode say(User u, String text) throws Exception {
        return om.readTree(
            mockMvc
                .perform(
                    post("/api/coach/message")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(om.writeValueAsBytes(Map.of("text", text, "localDate", TODAY.toString())))
                        .with(as(u))
                )
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString(java.nio.charset.StandardCharsets.UTF_8)
        );
    }

    private JsonNode act(User u, long actionId, String what) throws Exception {
        return om.readTree(
            mockMvc
                .perform(post("/api/coach/actions/" + actionId + "/" + what).with(as(u)))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString()
        );
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> sentSteps() {
        ArgumentCaptor<Map<String, Object>> body = ArgumentCaptor.forClass(Map.class);
        verify(mlServiceClient, org.mockito.Mockito.atLeastOnce()).coachStep(any(), body.capture(), anyString());
        return body.getAllValues();
    }

    private List<AiFeedback> feedbackOf(User u) {
        Long id = profileOf(u).getId();
        return aiFeedbackRepository.findAll().stream().filter(f -> f.getProfile().getId().equals(id)).toList();
    }

    private ProgressLog logOf(User u, LocalDate date) {
        return progressLogRepository.findFirstByProfileIdAndLogDateOrderByIdAsc(profileOf(u).getId(), date).orElse(null);
    }

    // ---------------------------------------------------------------- check-ins: applied at once, undoable

    @Test
    void aCheckInIsLoggedAtOnceAndTheModelSeesWhatChanged() throws Exception {
        User alex = userWithPlan();
        model(calls("log_checkin", Map.of("date", TODAY.toString(), "weightKg", 79.5, "workoutDone", true)), reply("answer", "Logged 79.5 kg, down 0.5."));

        JsonNode answer = say(alex, "79.5 today, trained");

        assertThat(answer.get("text").asText()).isEqualTo("Logged 79.5 kg, down 0.5.");
        JsonNode action = answer.get("actions").get(0);
        assertThat(action.get("tool").asText()).isEqualTo("log_checkin");
        assertThat(action.get("status").asText()).isEqualTo("APPLIED");
        assertThat(action.get("undoable").asBoolean()).isTrue();
        assertThat(logOf(alex, TODAY).getWeightKg()).isEqualByComparingTo("79.5");
        assertThat(logOf(alex, TODAY).getCompletedWorkout()).isTrue();
        assertThat(profileOf(alex).getWeightKg()).isEqualByComparingTo("79.5");

        List<Map<String, Object>> sent = sentSteps();
        assertThat(sent).hasSize(2);
        @SuppressWarnings("unchecked")
        Map<String, Object> result = (Map<String, Object>) ((Map<String, Object>) ((List<Map<String, Object>>) sent.get(1).get("steps")).get(0).get("results")).get("c0");
        assertThat(result.get("applied")).isEqualTo(true);
        assertThat(result.get("previousWeightKg")).isEqualTo(80.0);
        assertThat(result.get("changeKg")).isEqualTo(-0.5);
        assertThat(sent.get(0).get("message")).isEqualTo("79.5 today, trained");
        @SuppressWarnings("unchecked")
        Map<String, Object> context = (Map<String, Object>) sent.get(0).get("context");
        assertThat(context.get("today")).isEqualTo(TODAY.toString());
        // the model provider is told nothing that names the user
        assertThat(context.toString()).doesNotContain("Alex").doesNotContain("@");
    }

    @Test
    void everyStepOfATurnGoesOutUnderOneTraceId() throws Exception {
        User alex = userWithPlan();
        model(calls("get_today", Map.of()), calls("get_progress", Map.of("periodDays", 7)), reply("answer", "Push day."));
        JsonNode answer = say(alex, "how am I doing");

        ArgumentCaptor<String> traces = ArgumentCaptor.forClass(String.class);
        verify(mlServiceClient, times(3)).coachStep(any(), any(), traces.capture());
        assertThat(traces.getAllValues()).containsOnly(traces.getValue());
        assertThat(answer.get("traceId").asText()).isEqualTo(traces.getValue());
    }

    @Test
    void undoingACheckInPutsBackWhatWasThereAndIsCounted() throws Exception {
        User alex = userWithPlan();
        model(calls("log_checkin", Map.of("date", TODAY.toString(), "weightKg", 79.0)), reply("answer", "Logged."));
        long actionId = say(alex, "79 today").get("actions").get(0).get("id").asLong();
        assertThat(logOf(alex, TODAY)).isNotNull();

        JsonNode undone = act(alex, actionId, "undo");
        assertThat(undone.get("ok").asBoolean()).isTrue();
        assertThat(undone.get("action").get("status").asText()).isEqualTo("UNDONE");
        assertThat(logOf(alex, TODAY)).isNull();
        assertThat(profileOf(alex).getWeightKg()).isEqualByComparingTo("80");
        assertThat(feedbackOf(alex)).singleElement().satisfies(f -> {
            assertThat(f.getFeature()).isEqualTo(AiFeature.CHECKIN);
            assertThat(f.getSignal()).isEqualTo(AiSignal.UNDONE);
        });

        assertThat(act(alex, actionId, "undo").get("ok").asBoolean()).isFalse();
    }

    @Test
    void undoingACheckInOnADayAlreadyLoggedRestoresThatDay() throws Exception {
        User alex = userWithPlan();
        model(calls("log_checkin", Map.of("date", TODAY.toString(), "mood", "Tired")), reply("answer", "Noted."));
        say(alex, "tired");
        model(calls("log_checkin", Map.of("date", TODAY.toString(), "mood", "Energetic", "workoutDone", true)), reply("answer", "Nice."));
        long second = say(alex, "trained, feel great").get("actions").get(0).get("id").asLong();

        act(alex, second, "undo");
        ProgressLog log = logOf(alex, TODAY);
        assertThat(log.getMood()).isEqualTo("Tired");
        assertThat(log.getCompletedWorkout()).isFalse();
    }

    @Test
    void aWeightFarFromTheLastWeighInWaitsForConfirmation() throws Exception {
        User alex = userWithPlan();
        model(calls("log_checkin", Map.of("date", TODAY.toString(), "weightKg", 300.0)), reply("answer", "That's a big change: confirm?"));
        JsonNode action = say(alex, "300kg").get("actions").get(0);

        assertThat(action.get("status").asText()).isEqualTo("PENDING");
        assertThat(action.get("confirmable").asBoolean()).isTrue();
        assertThat(logOf(alex, TODAY)).isNull();

        JsonNode confirmed = act(alex, action.get("id").asLong(), "confirm");
        assertThat(confirmed.get("ok").asBoolean()).isTrue();
        assertThat(logOf(alex, TODAY).getWeightKg()).isEqualByComparingTo("300");
        assertThat(confirmed.get("action").get("undoable").asBoolean()).isTrue();
    }

    @Test
    void impossibleCheckInsAreRefusedAndNothingIsSaved() throws Exception {
        User alex = userWithPlan();
        model(
            calls(
                "log_checkin",
                Map.of("date", TODAY.plusDays(1).toString(), "weightKg", 79.0),
                "log_checkin",
                Map.of("date", TODAY.minusDays(30).toString(), "weightKg", 79.0),
                "log_checkin",
                Map.of("date", TODAY.toString(), "weightKg", 1000.0),
                "log_checkin",
                Map.of("date", TODAY.toString(), "mood", "Ecstatic")
            ),
            reply("clarify", "Which day?")
        );
        JsonNode answer = say(alex, "log stuff");

        assertThat(answer.get("actions")).isEmpty();
        assertThat(progressLogRepository.findAll().stream().filter(l -> l.getProfile().getId().equals(profileOf(alex).getId()))).isEmpty();
        @SuppressWarnings("unchecked")
        Map<String, Object> results = (Map<String, Object>) ((List<Map<String, Object>>) sentSteps().get(1).get("steps")).get(0).get("results");
        assertThat(results.values()).allSatisfy(r -> assertThat(((Map<?, ?>) r).containsKey("error")).isTrue());
    }

    // ---------------------------------------------------------------- proposals: nothing changes until confirmed

    @Test
    void aMealSwapIsProposedAndOnlyAppliedOnConfirm() throws Exception {
        User alex = userWithPlan();
        when(mlServiceClient.mealSwap(any(), any())).thenReturn(Map.of("meal", meal("Chicken Stir-fry", 690), "status", "ok", "traceId", "swap-trace-0001"));
        model(calls("swap_meal", Map.of("day", 3, "slot", "dinner", "request", "no oven")), reply("answer", "Wednesday dinner would become Chicken Stir-fry."));

        JsonNode action = say(alex, "change wednesday dinner, no oven").get("actions").get(0);
        assertThat(action.get("status").asText()).isEqualTo("PENDING");
        assertThat(action.get("meal").get("name").asText()).isEqualTo("Chicken Stir-fry");
        assertThat(action.get("lines").get(0).asText()).isEqualTo("Instead of: Salmon 3");
        assertThat(om.readTree(planRepository.findFirstByProfileIdOrderByCreatedAtDesc(profileOf(alex).getId()).orElseThrow().getMealPlanJson()).at("/3/dinner/name").asText()).isEqualTo("Salmon 3");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> swapRequest = ArgumentCaptor.forClass(Map.class);
        verify(mlServiceClient).mealSwap(any(), swapRequest.capture());
        assertThat(swapRequest.getValue().get("request")).isEqualTo("no oven");
        assertThat(swapRequest.getValue().get("allergies")).isEqualTo(List.of("PEANUT"));

        JsonNode confirmed = act(alex, action.get("id").asLong(), "confirm");
        assertThat(confirmed.get("ok").asBoolean()).isTrue();
        assertThat(confirmed.get("plan")).isNotNull();
        assertThat(om.readTree(planRepository.findFirstByProfileIdOrderByCreatedAtDesc(profileOf(alex).getId()).orElseThrow().getMealPlanJson()).at("/3/dinner/name").asText()).isEqualTo("Chicken Stir-fry");
        assertThat(feedbackOf(alex)).singleElement().satisfies(f -> {
            assertThat(f.getFeature()).isEqualTo(AiFeature.MEAL_SWAP);
            assertThat(f.getSignal()).isEqualTo(AiSignal.ACCEPTED);
            assertThat(f.getSubject()).isEqualTo("Chicken Stir-fry");
            assertThat(f.getTraceId()).isEqualTo("swap-trace-0001");
        });
        // a confirmed proposal cannot be confirmed twice
        assertThat(act(alex, action.get("id").asLong(), "confirm").get("ok").asBoolean()).isFalse();
    }

    @Test
    void anOffPlanDayIsRepairedOnlyOnConfirmAndCanBeUndone() throws Exception {
        User alex = userWithPlan();
        when(mlServiceClient.rebalance(any())).thenReturn(lighterDinner());
        model(calls("rebalance_today", Map.of()), reply("answer", "A lighter dinner keeps today on target, once you confirm."));

        JsonNode action = say(alex, "I had a massive lunch, what now?").get("actions").get(0);
        assertThat(action.get("status").asText()).isEqualTo("PENDING");
        assertThat(action.get("lines").get(0).asText()).isEqualTo("Dinner: 700 \u2192 520 kcal");
        String path = "/" + (TODAY.getDayOfWeek().getValue() % 7) + "/dinner/calories";
        assertThat(om.readTree(planRepository.findFirstByProfileIdOrderByCreatedAtDesc(profileOf(alex).getId()).orElseThrow().getMealPlanJson()).at(path).asInt()).isEqualTo(700);

        JsonNode confirmed = act(alex, action.get("id").asLong(), "confirm");
        assertThat(confirmed.get("ok").asBoolean()).isTrue();
        assertThat(om.readTree(planRepository.findFirstByProfileIdOrderByCreatedAtDesc(profileOf(alex).getId()).orElseThrow().getMealPlanJson()).at(path).asInt()).isEqualTo(520);
        assertThat(feedbackOf(alex)).singleElement().satisfies(f -> assertThat(f.getFeature()).isEqualTo(AiFeature.PLAN_REPAIR));

        JsonNode undone = act(alex, action.get("id").asLong(), "undo");
        assertThat(undone.get("ok").asBoolean()).isTrue();
        assertThat(om.readTree(planRepository.findFirstByProfileIdOrderByCreatedAtDesc(profileOf(alex).getId()).orElseThrow().getMealPlanJson()).at(path).asInt()).isEqualTo(700);
    }

    @Test
    void aDayOnTrackNeedsNoProposal() throws Exception {
        User alex = userWithPlan();
        when(mlServiceClient.rebalance(any())).thenReturn(Map.of("status", "on_track", "meals", Map.of(), "day", Map.of("targetKcal", 2150, "plannedKcal", 2150)));
        model(calls("rebalance_today", Map.of()), reply("answer", "You're on track."));
        JsonNode turn = say(alex, "did I eat too much today?");
        assertThat(turn.get("actions")).isEmpty();
        Map<String, Object> toolResult = sentSteps().get(1);
        assertThat(om.writeValueAsString(toolResult)).contains("on_track");
    }

    private static Map<String, Object> lighterDinner() {
        Map<String, Object> dinner = new LinkedHashMap<>();
        dinner.put("name", "Salmon");
        dinner.put("calories", 520);
        dinner.put("macros", Map.of("p", 38, "c", 40, "f", 15));
        dinner.put("ingredients", List.of("1 smaller thing"));
        dinner.put("foods", List.of());
        dinner.put("before", 700);
        Map<String, Object> day = new LinkedHashMap<>();
        for (String k : List.of("targetKcal", "targetProteinG", "eatenKcal", "eatenProteinG", "plannedKcal", "plannedProteinG", "adjustedKcal", "adjustedProteinG")) {
            day.put(k, 1000);
        }
        return Map.of("status", "adjusted", "meals", Map.of("dinner", dinner), "day", day);
    }

    @Test
    void aDeclinedProposalChangesNothingAndIsCounted() throws Exception {
        User alex = userWithPlan();
        model(calls("set_week_constraint", Map.of("maxSessions", 2)), reply("answer", "Two sessions this week, once you confirm."));
        JsonNode action = say(alex, "only twice this week").get("actions").get(0);
        assertThat(action.get("lines").get(0).asText()).startsWith("2 training sessions");

        act(alex, action.get("id").asLong(), "decline");
        assertThat(om.readTree(planRepository.findFirstByProfileIdOrderByCreatedAtDesc(profileOf(alex).getId()).orElseThrow().getDetailsJson()).get("weekConstraint").isNull()).isTrue();
        assertThat(feedbackOf(alex)).singleElement().satisfies(f -> assertThat(f.getSignal()).isEqualTo(AiSignal.DECLINED));
        assertThat(act(alex, action.get("id").asLong(), "confirm").get("ok").asBoolean()).isFalse();
    }

    @Test
    void onlyOneProposalIsMadePerTurn() throws Exception {
        User alex = userWithPlan();
        model(
            calls("set_week_constraint", Map.of("maxSessions", 2), "update_preferences", Map.of("addDislikes", List.of("cilantro"))),
            reply("answer", "One thing at a time.")
        );
        JsonNode answer = say(alex, "two sessions and no cilantro");
        assertThat(answer.get("actions")).hasSize(1);
        assertThat(answer.get("actions").get(0).get("tool").asText()).isEqualTo("set_week_constraint");
    }

    @Test
    void aNewProposalReplacesTheOneStillWaiting() throws Exception {
        User alex = userWithPlan();
        model(calls("set_week_constraint", Map.of("maxSessions", 2)), reply("answer", "Twice?"));
        long first = say(alex, "twice this week").get("actions").get(0).get("id").asLong();
        model(calls("set_week_constraint", Map.of("maxSessions", 3)), reply("answer", "Three times?"));
        say(alex, "actually three");

        assertThat(act(alex, first, "confirm").get("ok").asBoolean()).isFalse();
    }

    @Test
    void preferencesCanOnlyGrowAndAreSavedOnConfirm() throws Exception {
        User alex = userWithPlan();
        model(calls("update_preferences", Map.of("addAllergies", List.of("SHELLFISH"), "addDislikes", List.of("cilantro"))), reply("answer", "Confirm?"));
        long id = say(alex, "allergic to shellfish, no cilantro").get("actions").get(0).get("id").asLong();
        assertThat(profileOf(alex).getAllergies()).isEqualTo("PEANUT");

        act(alex, id, "confirm");
        UserProfile profile = profileOf(alex);
        assertThat(profile.getAllergies()).isEqualTo("PEANUT,SHELLFISH");
        assertThat(profile.getFoodDislikes()).contains("mushrooms").contains("cilantro");
    }

    @Test
    void oneUserCannotActOnAnothersChanges() throws Exception {
        User alex = userWithPlan();
        User sam = userWithPlan();
        model(calls("set_week_constraint", Map.of("maxSessions", 2)), reply("answer", "Twice?"));
        long id = say(alex, "twice").get("actions").get(0).get("id").asLong();

        assertThat(act(sam, id, "confirm").get("ok").asBoolean()).isFalse();
        assertThat(act(sam, id, "undo").get("ok").asBoolean()).isFalse();
        assertThat(act(alex, id, "confirm").get("ok").asBoolean()).isTrue();
    }

    // ---------------------------------------------------------------- when today doesn't go to plan

    /** The most recent day, no later than today, that the user's plan has a session on. */
    private LocalDate lastSessionDay(User u) {
        UserProfile profile = profileOf(u);
        return transactionTemplate.execute(s -> {
            UserProfile p = userProfileRepository.findById(profile.getId()).orElseThrow();
            for (LocalDate d = TODAY; ; d = d.minusDays(1)) {
                if (trainingService.day(p, d).training()) {
                    return d;
                }
            }
        });
    }

    @Test
    void theCoachAdjustsTodayOnlyOnceConfirmedAndCanPutItBack() throws Exception {
        User alex = userWithPlan();
        LocalDate day = lastSessionDay(alex);
        Long profileId = profileOf(alex).getId();
        long id = transactionTemplate.execute(s -> {
            UserProfile p = userProfileRepository.findById(profileId).orElseThrow();
            CoachTools.Outcome outcome = coachTools.execute("adjust_today", Map.of("minutes", 25, "avoid", "knee"), p, day, "trace-adjust", true);
            assertThat(outcome.result().get("awaitingConfirmation")).isEqualTo(true);
            assertThat((Integer) outcome.result().get("minutes")).isLessThan((Integer) outcome.result().get("plannedMinutes"));
            assertThat(outcome.action().getPreviewJson()).contains("knee").contains("Today only");
            // nothing changes until the user confirms
            assertThat(trainingService.overrideOn(p, day).isEmpty()).isTrue();
            return outcome.action().getId();
        });

        assertThat(act(alex, id, "confirm").get("ok").asBoolean()).isTrue();
        transactionTemplate.executeWithoutResult(s -> {
            UserProfile p = userProfileRepository.findById(profileId).orElseThrow();
            assertThat(trainingService.overrideOn(p, day).avoid()).isEqualTo("knee");
            assertThat(trainingService.day(p, day).exercises()).allSatisfy(e ->
                assertThat(com.yxw1268.fyp.service.training.ExerciseLibrary.get(e.id()).joints()).doesNotContain("knee")
            );
        });

        assertThat(act(alex, id, "undo").get("ok").asBoolean()).isTrue();
        transactionTemplate.executeWithoutResult(s ->
            assertThat(trainingService.overrideOn(userProfileRepository.findById(profileId).orElseThrow(), day).isEmpty()).isTrue()
        );
    }

    @Test
    void onlyDumbbellsAtHomeChangesTheSessionsOnceConfirmedAndCanBeUndone() throws Exception {
        User alex = userWithPlan();
        LocalDate day = lastSessionDay(alex);
        Long profileId = profileOf(alex).getId();
        String before = profileOf(alex).getEquipment();
        long id = transactionTemplate.execute(s -> {
            UserProfile p = userProfileRepository.findById(profileId).orElseThrow();
            CoachTools.Outcome outcome = coachTools.execute("set_equipment", Map.of("mode", "only", "equipment", List.of("dumbbells")), p, day, "trace-kit", true);
            assertThat(outcome.result().get("awaitingConfirmation")).isEqualTo(true);
            assertThat(outcome.action().getPreviewJson()).contains("a full gym").contains("dumbbells");
            assertThat(p.getEquipment()).isEqualTo(before);
            assertThat(coachTools.execute("set_equipment", Map.of("mode", "only", "equipment", List.of("treadmill")), p, day, "t", true).result()).containsKey("error");
            return outcome.action().getId();
        });

        assertThat(act(alex, id, "confirm").get("ok").asBoolean()).isTrue();
        transactionTemplate.executeWithoutResult(s -> {
            UserProfile p = userProfileRepository.findById(profileId).orElseThrow();
            assertThat(p.getEquipment()).isEqualTo("dumbbells");
            assertThat(trainingService.day(p, day).exercises())
                .isNotEmpty()
                .allSatisfy(e -> assertThat(java.util.Set.of("dumbbells")).containsAll(com.yxw1268.fyp.service.training.ExerciseLibrary.get(e.id()).equipment()));
            assertThat(coachTools.execute("set_equipment", Map.of("mode", "only", "equipment", List.of("dumbbells")), p, day, "t", true).result())
                .containsEntry("unchanged", true);
        });

        assertThat(act(alex, id, "undo").get("ok").asBoolean()).isTrue();
        assertThat(profileOf(alex).getEquipment()).isEqualTo(before);
    }

    @Test
    void theCoachChecksWhatItAdjusts() throws Exception {
        User alex = userWithPlan();
        Long profileId = profileOf(alex).getId();
        transactionTemplate.executeWithoutResult(s -> {
            UserProfile p = userProfileRepository.findById(profileId).orElseThrow();
            assertThat(coachTools.execute("adjust_today", Map.of("avoid", "nose"), p, TODAY, "t", true).result()).containsKey("error");
            assertThat(coachTools.execute("adjust_today", Map.of(), p, TODAY, "t", true).result()).containsKey("error");
            assertThat(coachTools.execute("adjust_today", Map.of("clear", true), p, TODAY, "t", true).result()).containsEntry("unchanged", true);
        });
    }

    @Test
    void aSessionCanBeMovedToARestDayOfThisWeek() throws Exception {
        User alex = userWithPlan();
        JsonNode days = om.readTree(planRepository.findFirstByProfileIdOrderByCreatedAtDesc(profileOf(alex).getId()).orElseThrow().getDetailsJson()).get("days");
        int from = -1;
        int to = -1;
        for (JsonNode d : days) {
            if (d.get("training").asBoolean() && from < 0) from = d.get("day").asInt();
            if (!d.get("training").asBoolean()) to = d.get("day").asInt();
        }
        int sessionsBefore = (int) java.util.stream.StreamSupport.stream(days.spliterator(), false).filter(d -> d.get("training").asBoolean()).count();

        // onto a day that already has a session: refused
        model(calls("set_week_constraint", Map.of("moveFrom", from, "moveTo", from == 6 ? 5 : from)), reply("answer", "Hmm."));
        assertThat(say(alex, "move it").get("actions")).isEmpty();

        model(calls("set_week_constraint", Map.of("moveFrom", from, "moveTo", to)), reply("answer", "Moved, once you confirm."));
        JsonNode action = say(alex, "move it to a rest day").get("actions").get(0);
        act(alex, action.get("id").asLong(), "confirm");
        JsonNode after = om.readTree(planRepository.findFirstByProfileIdOrderByCreatedAtDesc(profileOf(alex).getId()).orElseThrow().getDetailsJson());
        assertThat(after.get("days").get(from).get("training").asBoolean()).isFalse();
        assertThat(after.get("days").get(to).get("training").asBoolean()).isTrue();
        assertThat(java.util.stream.StreamSupport.stream(after.get("days").spliterator(), false).filter(d -> d.get("training").asBoolean())).hasSize(sessionsBefore);
        assertThat(after.get("weekConstraint").get("moves").get(0).get("from").asInt()).isEqualTo(from);
    }

    @Test
    void aMissedSessionIsRaisedTheNextDayWithARestDayToMoveItTo() throws Exception {
        User alex = userWithPlan();
        Long profileId = profileOf(alex).getId();
        transactionTemplate.executeWithoutResult(s -> {
            UserProfile p = userProfileRepository.findById(profileId).orElseThrow();
            Lang en = Lang.EN;
            // a day after a session, not a Sunday, with a rest day later in the week
            LocalDate day = TODAY.minusDays(14);
            while (!(CoachTools.dayIndex(day) > 0 && trainingService.day(p, day.minusDays(1)).training())) {
                day = day.plusDays(1);
            }
            LocalDate today = day;
            // someone who joined yesterday missed nothing
            p.setCreatedAt(today.minusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant());
            assertThat(coachService.missedSession(p, today, List.of(), en)).isEmpty();

            p.setCreatedAt(today.minusDays(20).atStartOfDay(ZoneOffset.UTC).toInstant());
            var missed = coachService.missedSession(p, today, List.of(), en).orElseThrow();
            assertThat(missed.text()).startsWith("Yesterday's");
            assertThat(missed.suggestions()).last().isEqualTo("Let it go this week");

            // called off yesterday: nothing to raise
            ProgressLog off = new ProgressLog();
            off.setProfile(p);
            off.setLogDate(today.minusDays(1));
            off.setCompletedWorkout(false);
            off.setWorkoutSkipped(true);
            off.setCreatedAt(Instant.now());
            assertThat(coachService.missedSession(p, today, List.of(off), en)).isEmpty();
        });
    }

    // ---------------------------------------------------------------- notes

    @Test
    void notesAreKeptShownToTheModelAndCanBeForgottenOrDeleted() throws Exception {
        User alex = userWithPlan();
        model(calls("remember", Map.of("category", "INJURY", "text", "Sore left knee")), reply("answer", "Noted."));
        JsonNode answer = say(alex, "my knee is sore");
        assertThat(answer.get("actions").get(0).get("tool").asText()).isEqualTo("remember");

        JsonNode notes = om.readTree(mockMvc.perform(get("/api/coach/notes").with(as(alex))).andReturn().getResponse().getContentAsString());
        assertThat(notes).hasSize(1);
        long noteId = notes.get(0).get("id").asLong();
        assertThat(notes.get(0).get("expiresAt").isNull()).isFalse(); // injuries expire

        model(calls("forget", Map.of("noteId", noteId)), reply("answer", "Forgotten."));
        long forgetId = say(alex, "my knee is fine now").get("actions").get(0).get("id").asLong();
        @SuppressWarnings("unchecked")
        Map<String, Object> context = (Map<String, Object>) sentSteps().get(sentSteps().size() - 2).get("context");
        assertThat((List<?>) context.get("notes")).hasSize(1);
        assertThat(coachService.notes(alex.getLogin())).isEmpty();

        act(alex, forgetId, "undo");
        List<CoachService.NoteView> restored = coachService.notes(alex.getLogin());
        assertThat(restored).singleElement().satisfies(n -> assertThat(n.text()).isEqualTo("Sore left knee"));

        mockMvc.perform(delete("/api/coach/notes/" + restored.get(0).id()).with(as(alex))).andExpect(status().isNoContent());
        assertThat(coachService.notes(alex.getLogin())).isEmpty();
    }

    @Test
    void aModelCannotForgetANoteThatIsNotTheUsers() throws Exception {
        User alex = userWithPlan();
        User sam = userWithPlan();
        model(calls("remember", Map.of("category", "GOAL", "text", "Half marathon")), reply("answer", "Noted."));
        say(sam, "half marathon in april");
        long samsNote = coachService.notes(sam.getLogin()).get(0).id();

        model(calls("forget", Map.of("noteId", samsNote)), reply("answer", "Hmm."));
        assertThat(say(alex, "forget that").get("actions")).isEmpty();
        assertThat(coachService.notes(sam.getLogin())).hasSize(1);
    }

    // ---------------------------------------------------------------- limits and failures

    @Test
    void whenTheModelIsUnreachableTheUserIsToldAndChangesAlreadyMadeStay() throws Exception {
        User alex = userWithPlan();
        when(mlServiceClient.coachStep(any(), any(), anyString()))
            .thenReturn(calls("log_checkin", Map.of("date", TODAY.toString(), "weightKg", 79.8)))
            .thenThrow(new IllegalStateException("down"));
        JsonNode answer = say(alex, "79.8");
        assertThat(answer.get("kind").asText()).isEqualTo("unavailable");
        assertThat(answer.get("actions")).hasSize(1);
        assertThat(logOf(alex, TODAY)).isNotNull();
    }

    @Test
    void theDailyLimitStopsMessagesBeforeAnyModelCall() throws Exception {
        User alex = userWithPlan();
        UserProfile profile = profileOf(alex);
        for (int i = 0; i < CoachService.DAILY_MESSAGE_LIMIT; i++) {
            CoachMessage m = new CoachMessage();
            m.setProfile(profile);
            m.setSender(CoachMessage.USER);
            m.setContent("hi " + i);
            m.setCreatedAt(Instant.now());
            messageRepository.save(m);
        }
        JsonNode answer = say(alex, "hi");
        assertThat(answer.get("kind").asText()).isEqualTo("limit");
        verify(mlServiceClient, never()).coachStep(any(), any(), anyString());
    }

    @Test
    void theTurnStopsAfterFourStepsAndTheLastMustReply() throws Exception {
        User alex = userWithPlan();
        model(calls("get_today", Map.of()), calls("get_today", Map.of()), calls("get_today", Map.of()), reply("answer", "Push day."));
        say(alex, "what's today");
        List<Map<String, Object>> sent = sentSteps();
        assertThat(sent).hasSize(4);
        assertThat(sent.get(3).get("final")).isEqualTo(true);
        assertThat(sent.get(0).get("final")).isEqualTo(false);
    }

    @Test
    void theConversationIsKeptAndSentBackAsHistory() throws Exception {
        User alex = userWithPlan();
        model(reply("answer", "Hi Alex!"));
        say(alex, "hi");
        model(reply("answer", "You're welcome."));
        say(alex, "thanks");

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> history = (List<Map<String, Object>>) sentSteps().get(1).get("history");
        assertThat(history).containsExactly(Map.of("role", "user", "text", "hi"), Map.of("role", "assistant", "text", "Hi Alex!"));

        JsonNode messages = om.readTree(mockMvc.perform(get("/api/coach/messages").with(as(alex))).andReturn().getResponse().getContentAsString());
        assertThat(messages).hasSize(4);
        assertThat(messages.get(1).get("suggestions").get(0).asText()).isEqualTo("What's next?");
    }

    // ---------------------------------------------------------------- the home screen

    @Test
    void theNudgeAsksAfterAnInjuryThenAWeighIn() throws Exception {
        User alex = userWithPlan();
        UserProfile profile = profileOf(alex);
        ProgressLog old = new ProgressLog();
        old.setProfile(profile);
        old.setLogDate(TODAY.minusDays(5));
        old.setWeightKg(new BigDecimal("80.2"));
        old.setCompletedWorkout(false);
        old.setCreatedAt(Instant.now());
        progressLogRepository.save(old);

        JsonNode weigh = om.readTree(mockMvc.perform(get("/api/coach/nudge").param("localDate", TODAY.toString()).with(as(alex))).andReturn().getResponse().getContentAsString());
        assertThat(weigh.get("text").asText()).contains("5 days ago");

        CoachNote note = new CoachNote();
        note.setProfile(profile);
        note.setCategory("INJURY");
        note.setContent("Sore knee");
        note.setCreatedAt(Instant.now().minus(9, ChronoUnit.DAYS));
        note.setExpiresAt(Instant.now().plus(21, ChronoUnit.DAYS));
        noteRepository.save(note);
        JsonNode injury = om.readTree(mockMvc.perform(get("/api/coach/nudge").param("localDate", TODAY.toString()).with(as(alex))).andReturn().getResponse().getContentAsString());
        assertThat(injury.get("text").asText()).contains("Sore knee");
    }

    // ---------------------------------------------------------------- account deletion

    @Test
    void deletingTheAccountDeletesWhatTheCoachHeld() throws Exception {
        User alex = userWithPlan();
        model(calls("remember", Map.of("category", "GOAL", "text", "Run 10k")), reply("answer", "Noted."));
        say(alex, "I want to run 10k");
        Long profileId = profileOf(alex).getId();

        mockMvc.perform(delete("/api/account").with(as(alex))).andExpect(status().isOk());

        assertThat(messageRepository.findAll().stream().filter(m -> m.getProfile().getId().equals(profileId))).isEmpty();
        assertThat(actionRepository.findAll().stream().filter(a -> a.getProfile().getId().equals(profileId))).isEmpty();
        assertThat(noteRepository.findAll().stream().filter(n -> n.getProfile().getId().equals(profileId))).isEmpty();
        createdLogins.remove(alex.getLogin());
    }

    // ---------------------------------------------------------------- the contract with the evals

    /**
     * The coach evals run against ml-service/evals/coach_fixture.json, which stands in for what the
     * tools here return. If the two drift apart the evals measure a coach that does not exist, so
     * every tool's result must have the fixture's keys, at every level.
     */
    @Test
    void toolResultsHaveTheShapeTheEvalsAssume() throws Exception {
        JsonNode fixture = om.readTree(Files.readString(Path.of("..", "ml-service", "evals", "coach_fixture.json")));
        User alex = userWithPlan();
        UserProfile profile = profileOf(alex);
        ProgressLog log = new ProgressLog();
        log.setProfile(profile);
        log.setLogDate(TODAY.minusDays(1));
        log.setWeightKg(new BigDecimal("80.4"));
        log.setCompletedWorkout(true);
        log.setMood("Energetic");
        log.setCreatedAt(Instant.now());
        progressLogRepository.save(log);
        when(mlServiceClient.mealSwap(any(), any())).thenReturn(Map.of("meal", meal("Stir-fry", 690), "status", "ok"));
        when(mlServiceClient.foodEstimate(any(), any(), anyString())).thenReturn(noodleDraft());
        when(mlServiceClient.rebalance(any())).thenReturn(lighterDinner());

        Map<String, Map<String, Object>> args = new LinkedHashMap<>();
        args.put("get_progress", Map.of("periodDays", 30));
        args.put("get_meal", Map.of("day", 3, "slot", "dinner"));
        args.put("open_page", Map.of("target", "progress"));
        args.put("log_checkin", Map.of("date", TODAY.toString(), "weightKg", 80.2));
        args.put("remember", Map.of("category", "GOAL", "text", "Run 10k"));
        args.put("log_food", Map.of("text", "a bowl of beef noodles", "date", TODAY.toString(), "slot", "lunch"));
        args.put("swap_meal", Map.of("day", 3, "slot", "dinner", "request", ""));
        args.put("set_week_constraint", Map.of("maxSessions", 2));
        args.put("update_preferences", Map.of("addDislikes", List.of("cilantro")));
        LocalDate sessionDay = lastSessionDay(alex);

        transactionTemplate.executeWithoutResult(s -> {
            UserProfile p = userProfileRepository.findById(profile.getId()).orElseThrow();
            assertSameShape("context", fixture.get("context"), om.valueToTree(coachTools.context(p, TODAY)));
            fixture
                .get("tools")
                .fieldNames()
                .forEachRemaining(tool -> {
                    Map<String, Object> result = coachTools.execute(tool, args.getOrDefault(tool, Map.of()), p, TODAY, "trace-contract-1", true).result();
                    assertSameShape(tool, fixture.get("tools").get(tool), om.valueToTree(result));
                });
            for (String tool : List.of("log_checkin", "log_food", "remember")) {
                Map<String, Object> result = coachTools.execute(tool, args.get(tool), p, TODAY, "trace-contract-1", true).result();
                assertSameShape("writes." + tool, fixture.get("writes").get(tool), om.valueToTree(result));
            }
            Long noteId = noteRepository.findCurrent(p.getId(), Instant.now()).get(0).getId();
            assertSameShape("writes.forget", fixture.get("writes").get("forget"), om.valueToTree(coachTools.execute("forget", Map.of("noteId", noteId), p, TODAY, "t", true).result()));
            for (String tool : List.of("swap_meal", "set_week_constraint", "update_preferences", "rebalance_today")) {
                Map<String, Object> result = coachTools.execute(tool, args.getOrDefault(tool, Map.of()), p, TODAY, "trace-contract-1", true).result();
                assertSameShape("proposals." + tool, fixture.get("proposals").get(tool), om.valueToTree(result));
            }
            Map<String, Object> adjusted = coachTools.execute("adjust_today", Map.of("minutes", 25), p, sessionDay, "trace-contract-1", true).result();
            assertSameShape("proposals.adjust_today", fixture.get("proposals").get("adjust_today"), om.valueToTree(adjusted));
            Map<String, Object> unusual = coachTools.execute("log_checkin", Map.of("date", TODAY.toString(), "weightKg", 300.0), p, TODAY, "t", true).result();
            assertSameShape("proposals.log_checkin", fixture.get("proposals").get("log_checkin"), om.valueToTree(unusual));
        });
    }

    private static Map<String, Object> noodleDraft() {
        Map<String, Object> draft = new LinkedHashMap<>();
        draft.put("isFood", true);
        draft.put(
            "items",
            List.of(
                Map.of("name", "Beef noodle soup", "grams", 550, "kcal", 610, "proteinG", 34.0, "carbG", 80.0, "fatG", 18.0, "source", "estimate"),
                Map.of("name", "Bok choy", "grams", 60, "kcal", 8, "proteinG", 0.9, "carbG", 1.3, "fatG", 0.1, "source", "table")
            )
        );
        draft.put("totals", Map.of("kcal", 618, "proteinG", 34.9));
        draft.put("fromTable", 0.013);
        draft.put("note", "");
        draft.put("traceId", "food-trace-1");
        return draft;
    }

    @Test
    @SuppressWarnings("unchecked")
    void foodTheUserMentionsIsLoggedAndCanBeUndone() throws Exception {
        User alex = userWithPlan();
        when(mlServiceClient.foodEstimate(any(), any(), anyString())).thenReturn(noodleDraft());
        model(calls("log_food", Map.of("text", "一碗牛肉面", "date", TODAY.toString(), "slot", "lunch")), reply("answer", "记下了。"));
        JsonNode action = say(alex, "中午吃了一碗牛肉面").get("actions").get(0);

        assertThat(action.get("tool").asText()).isEqualTo("log_food");
        assertThat(action.get("status").asText()).isEqualTo("APPLIED");
        assertThat(action.get("undoable").asBoolean()).isTrue();
        assertThat(action.get("title").asText()).isEqualTo("Logged: Beef noodle soup, Bok choy");
        List<FoodLog> logs = foodLogRepository.findByProfileIdAndLogDateOrderByCreatedAtAscIdAsc(profileOf(alex).getId(), TODAY);
        assertThat(logs).singleElement().satisfies(l -> {
            assertThat(l.getKcal()).isEqualTo(618);
            assertThat(l.getSlot()).isEqualTo("lunch");
            assertThat(l.getSource()).isEqualTo(FoodLog.COACH);
        });
        // the model's words went to the food service, which gives the numbers
        ArgumentCaptor<Map<String, Object>> request = ArgumentCaptor.forClass(Map.class);
        verify(mlServiceClient).foodEstimate(any(), request.capture(), anyString());
        assertThat(request.getValue()).containsEntry("text", "一碗牛肉面");

        // the next step sees what was eaten today
        model(calls("get_today", Map.of()), reply("answer", "So far 618 kcal."));
        say(alex, "how much have I eaten?");
        List<Map<String, Object>> sent = sentSteps();
        Map<String, Object> today = (Map<String, Object>) ((Map<String, Object>) ((List<Map<String, Object>>) sent.get(sent.size() - 1).get("steps")).get(0).get("results")).get("c0");
        assertThat((Map<String, Object>) today.get("eaten")).containsEntry("kcal", 618);

        JsonNode undone = act(alex, action.get("id").asLong(), "undo");
        assertThat(undone.get("ok").asBoolean()).isTrue();
        assertThat(foodLogRepository.findByProfileIdAndLogDateOrderByCreatedAtAscIdAsc(profileOf(alex).getId(), TODAY)).isEmpty();
        assertThat(feedbackOf(alex)).anySatisfy(f -> assertThat(f.getFeature()).isEqualTo(AiFeature.FOOD_LOG));
    }

    @Test
    @SuppressWarnings("unchecked")
    void foodThatCannotBeReadIsAnErrorForTheModelNotAFailedTurn() throws Exception {
        User alex = userWithPlan();
        when(mlServiceClient.foodEstimate(any(), any(), anyString())).thenThrow(
            org.springframework.web.client.HttpClientErrorException.create(org.springframework.http.HttpStatus.UNPROCESSABLE_ENTITY, "x", null, null, null)
        );
        model(calls("log_food", Map.of("text", "the usual", "date", TODAY.toString())), reply("clarify", "What did you have?"));
        JsonNode reply = say(alex, "had the usual");
        assertThat(reply.get("kind").asText()).isEqualTo("clarify");
        Map<String, Object> result = (Map<String, Object>) ((Map<String, Object>) ((List<Map<String, Object>>) sentSteps().get(1).get("steps")).get(0).get("results")).get("c0");
        assertThat((String) result.get("error")).contains("could not be worked out");
        assertThat(foodLogRepository.findByProfileIdAndLogDateOrderByCreatedAtAscIdAsc(profileOf(alex).getId(), TODAY)).isEmpty();
    }

    /** Keys whose children are data (meal slots, mood names), not part of the shape. */
    private static final Set<String> DATA_KEYED = Set.of("meals", "moods");

    private static void assertSameShape(String where, JsonNode expected, JsonNode actual) {
        if (expected == null || expected.isNull() || actual == null || actual.isNull()) {
            return;
        }
        if (expected.isObject()) {
            assertThat(actual.isObject()).as(where + " is an object").isTrue();
            Set<String> want = new TreeSet<>();
            expected.fieldNames().forEachRemaining(k -> {
                if (!k.startsWith("_")) {
                    want.add(k);
                }
            });
            Set<String> got = new TreeSet<>();
            actual.fieldNames().forEachRemaining(got::add);
            assertThat(got).as(where + " keys").isEqualTo(want);
            for (String key : want) {
                if (!DATA_KEYED.contains(key)) {
                    assertSameShape(where + "." + key, expected.get(key), actual.get(key));
                }
            }
        } else if (expected.isArray() && expected.size() > 0 && actual.isArray() && actual.size() > 0) {
            assertSameShape(where + "[0]", expected.get(0), actual.get(0));
        }
    }
}
