package com.yxw1268.fyp.web.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yxw1268.fyp.IntegrationTest;
import com.yxw1268.fyp.domain.User;
import com.yxw1268.fyp.domain.UserProfile;
import com.yxw1268.fyp.domain.enumeration.ActivityLevel;
import com.yxw1268.fyp.domain.enumeration.DietPref;
import com.yxw1268.fyp.domain.enumeration.Goal;
import com.yxw1268.fyp.domain.enumeration.MetabolicProfile;
import com.yxw1268.fyp.repository.PlanRepository;
import com.yxw1268.fyp.repository.ProgressLogRepository;
import com.yxw1268.fyp.repository.UserProfileRepository;
import com.yxw1268.fyp.repository.UserRepository;
import com.yxw1268.fyp.repository.WorkoutSetRepository;
import com.yxw1268.fyp.security.AuthoritiesConstants;
import com.yxw1268.fyp.service.MlServiceClient;
import com.yxw1268.fyp.service.UserService;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.commons.lang3.RandomStringUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** Training: setup, today's session with suggested loads, logging sets, swaps, finishing, level-ups. */
@AutoConfigureMockMvc
@IntegrationTest
class TrainingIT {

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
    private ProgressLogRepository progressLogRepository;

    @Autowired
    private WorkoutSetRepository setRepository;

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
                    setRepository.deleteAll(setRepository.findAll().stream().filter(s -> s.getProfile().getId().equals(profile.getId())).toList());
                    progressLogRepository.deleteAll(
                        progressLogRepository.findAll().stream().filter(l -> l.getProfile().getId().equals(profile.getId())).toList()
                    );
                    planRepository.deleteAll(planRepository.findAll().stream().filter(p -> p.getProfile().getId().equals(profile.getId())).toList());
                    userProfileRepository.delete(profile);
                });
            userService.deleteUser(login);
        }
        createdLogins.clear();
    }

    @Test
    void choosingThreeDaysGivesThreeFullBodySessionsWithSuggestedLoads() throws Exception {
        User u = newUser();
        JsonNode setup = json(putJson(u, "/api/training/setup", Map.of("days", 3, "minutes", 45, "experience", 1)));
        assertThat(setup.get("configured").asBoolean()).isTrue();
        assertThat(setup.get("days").asInt()).isEqualTo(3);

        JsonNode week = read(u, "/api/training/week?date=" + TODAY);
        assertThat(week.get("sessions").asInt()).isEqualTo(3);
        List<String> sessions = new ArrayList<>();
        week.get("days").forEach(d -> sessions.add(d.get("session").asText()));
        assertThat(sessions).containsExactly("Rest", "FullBody", "Rest", "FullBody", "Rest", "FullBody", "Rest");
        week.get("days").forEach(d -> {
            if (d.get("training").asBoolean()) {
                assertThat(d.get("minutes").asInt()).isBetween(15, 45);
                assertThat(d.get("exercises").get(0).get("zh").asText()).isNotBlank();
            }
        });

        JsonNode day = read(u, "/api/training/day?date=" + lastTrainingDay(Set.of(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY)));
        assertThat(day.get("training").asBoolean()).isTrue();
        assertThat(day.get("unit").asText()).isEqualTo("kg");
        JsonNode first = day.get("exercises").get(0);
        assertThat(first.get("role").asText()).isEqualTo("MAIN");
        assertThat(first.get("reason").asText()).isEqualTo("start");
        assertThat(first.get("weightKg").asDouble()).isPositive();
        assertThat(first.get("name").get("en").asText()).isNotBlank();
        assertThat(first.get("cues").get("zh").asText()).isNotBlank();
    }

    @Test
    void whatWasLiftedDecidesTheNextSuggestion() throws Exception {
        User u = newUser();
        putJson(u, "/api/training/setup", Map.of("days", 3)).andExpect(status().isOk());
        LocalDate day = lastTrainingDay(Set.of(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY));
        LocalDate before = day.minusDays(1);
        JsonNode main = weighted(read(u, "/api/training/day?date=" + day));
        String id = main.get("id").asText();
        int sets = main.get("sets").asInt();
        int low = main.get("low").asInt();

        // the session before: every set at the bottom of the range, at 40 kg
        for (int i = 0; i < sets; i++) {
            logSet(u, before, id, i, 40.0, low).andExpect(status().isOk());
        }
        // correcting a set replaces it rather than adding one
        logSet(u, before, id, 0, 40.0, low).andExpect(status().isOk());
        assertThat(setRepository.findAll().stream().filter(s -> s.getExerciseId().equals(id) && s.getLogDate().equals(before)).count()).isEqualTo(sets);

        JsonNode next = find(read(u, "/api/training/day?date=" + day), id);
        assertThat(next.get("weightKg").asDouble()).isEqualTo(40.0);
        assertThat(next.get("reps").asInt()).isEqualTo(low + 1);
        assertThat(next.get("reason").asText()).isEqualTo("add_reps");
        assertThat(next.get("params").get("reps")).hasSize(sets);

        // today, heavier: a personal best, the workout counts as done, and next time is worked out
        for (int i = 0; i < sets; i++) {
            logSet(u, day, id, i, 45.0, low).andExpect(status().isOk());
        }
        assertThat(find(read(u, "/api/training/day?date=" + day), id).get("done")).hasSize(sets);
        JsonNode summary = json(send(u, "/api/training/finish", Map.of("localDate", day.toString())));
        assertThat(summary.get("sets").asInt()).isEqualTo(sets);
        assertThat(summary.get("volumeKg").asDouble()).isPositive();
        assertThat(summary.get("records")).hasSize(1);
        assertThat(summary.get("records").get(0).get("exerciseId").asText()).isEqualTo(id);
        assertThat(summary.get("nextTime").get(0).get("weightKg").asDouble()).isEqualTo(45.0);
        UserProfile profile = profileOf(u);
        assertThat(progressLogRepository.findFirstByProfileIdAndLogDateOrderByIdAsc(profile.getId(), day).orElseThrow().getCompletedWorkout()).isTrue();
        assertThat(read(u, "/api/training/day?date=" + day).get("completed").asBoolean()).isTrue();

        // a set can be taken back
        mockMvc.perform(delete("/api/training/sets?date=" + day + "&exerciseId=" + id + "&setIndex=0").with(as(u))).andExpect(status().isNoContent());
        assertThat(find(read(u, "/api/training/day?date=" + day), id).get("done")).hasSize(sets - 1);
    }

    @Test
    void aSwapLastsAndCanBeUndone() throws Exception {
        User u = newUser();
        putJson(u, "/api/training/setup", Map.of("days", 3)).andExpect(status().isOk());
        LocalDate day = lastTrainingDay(Set.of(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY));
        String id = read(u, "/api/training/day?date=" + day).get("exercises").get(0).get("id").asText();

        JsonNode alternatives = read(u, "/api/training/alternatives?exerciseId=" + id);
        assertThat(alternatives.size()).isPositive();
        String other = alternatives.get(0).get("id").asText();

        JsonNode swapped = json(send(u, "/api/training/swap", Map.of("localDate", day.toString(), "from", id, "to", other)));
        assertThat(swapped.get("exercises").get(0).get("id").asText()).isEqualTo(other);
        // it lasts: next week's same session has it too
        assertThat(read(u, "/api/training/day?date=" + day).get("exercises").get(0).get("id").asText()).isEqualTo(other);

        JsonNode back = json(send(u, "/api/training/swap", Map.of("localDate", day.toString(), "from", other, "to", id)));
        assertThat(back.get("exercises").get(0).get("id").asText()).isEqualTo(id);
        assertThat(profileOf(u).getExerciseSwaps()).isEqualTo("{}");

        // something from another movement can't stand in
        send(u, "/api/training/swap", Map.of("localDate", day.toString(), "from", id, "to", "db_curl")).andExpect(status().isBadRequest());
    }

    @Test
    void masteringABodyweightExerciseMovesOnToTheHarderOne() throws Exception {
        User u = newUser();
        putJson(u, "/api/training/setup", Map.of("days", 3, "equipment", List.of(), "experience", 1)).andExpect(status().isOk());
        LocalDate day = lastTrainingDay(Set.of(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY));
        JsonNode exercises = read(u, "/api/training/day?date=" + day).get("exercises");
        JsonNode easy = null;
        for (JsonNode e : exercises) {
            if ("reps".equals(e.get("load").asText()) && e.get("levelUp").isNull() && hasHarder(e.get("id").asText())) {
                easy = e;
                break;
            }
        }
        assertThat(easy).as("a bodyweight exercise with a harder version").isNotNull();
        String id = easy.get("id").asText();
        for (int i = 0; i < easy.get("sets").asInt(); i++) {
            logSet(u, day, id, i, null, easy.get("high").asInt()).andExpect(status().isOk());
        }
        JsonNode summary = json(send(u, "/api/training/finish", Map.of("localDate", day.toString())));
        assertThat(summary.get("levelUps")).hasSize(1);
        String harder = summary.get("levelUps").get(0).get("nextId").asText();
        assertThat(profileOf(u).getExerciseSwaps()).contains(harder);
        List<String> ids = new ArrayList<>();
        read(u, "/api/training/day?date=" + day).get("exercises").forEach(e -> ids.add(e.get("id").asText()));
        assertThat(ids).contains(harder);
    }

    @Test
    void strengthIsTrendedLiftByLift() throws Exception {
        User u = newUser();
        LocalDate first = TODAY.minusDays(6);
        LocalDate second = TODAY.minusDays(2);
        for (int i = 0; i < 3; i++) {
            logSet(u, first, "goblet_squat", i, 20.0, 10).andExpect(status().isOk());
            logSet(u, second, "goblet_squat", i, 22.0, 10).andExpect(status().isOk());
        }
        // once only: not a trend yet; bodyweight: nothing to trend
        logSet(u, second, "db_curl", 0, 10.0, 12).andExpect(status().isOk());
        logSet(u, second, "push_up", 0, null, 15).andExpect(status().isOk());

        JsonNode progress = read(u, "/api/training/progress?date=" + TODAY + "&days=28");
        assertThat(progress.get("sessions").asInt()).isEqualTo(2);
        assertThat(progress.get("sets").asInt()).isEqualTo(8);
        assertThat(progress.get("lifts")).hasSize(1);
        JsonNode squat = progress.get("lifts").get(0);
        assertThat(squat.get("exerciseId").asText()).isEqualTo("goblet_squat");
        assertThat(squat.get("points")).hasSize(2);
        assertThat(squat.get("points").get(0).get("e1rmKg").asDouble()).isEqualTo(26.7);
        assertThat(squat.get("changePct").asDouble()).isEqualTo(10.0);
    }

    @Test
    void badInputIsRefused() throws Exception {
        User u = newUser();
        putJson(u, "/api/training/setup", Map.of("equipment", List.of("spaceship"))).andExpect(status().isBadRequest());
        putJson(u, "/api/training/setup", Map.of("days", 9)).andExpect(status().isBadRequest());
        logSet(u, TODAY, "no_such_lift", 0, 20.0, 8).andExpect(status().isBadRequest());
        logSet(u, TODAY.minusDays(30), "goblet_squat", 0, 20.0, 8).andExpect(status().isBadRequest());
        logSet(u, TODAY, "goblet_squat", 0, 900.0, 8).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/training/day")).andExpect(status().isUnauthorized());
    }

    @Test
    void anUpdateOfTheRestOfTheProfileKeepsTheTrainingSetup() throws Exception {
        User u = newUser();
        putJson(u, "/api/training/setup", Map.of("days", 4, "equipment", List.of("dumbbells", "bench"), "unit", "lb")).andExpect(status().isOk());
        UserProfile profile = profileOf(u);
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("id", profile.getId());
        dto.put("age", 31);
        dto.put("heightCm", 170);
        dto.put("weightKg", 70);
        dto.put("activityLevel", "MODERATE");
        dto.put("goal", "MAINTAIN");
        dto.put("dietPref", "BALANCED");
        dto.put("metabolicProfile", "PROFILE_1");
        dto.put("createdAt", Instant.now().toString());
        putJson(u, "/api/user-profiles/" + profile.getId(), dto).andExpect(status().isOk());
        JsonNode setup = read(u, "/api/training/setup");
        assertThat(setup.get("days").asInt()).isEqualTo(4);
        assertThat(setup.get("equipment")).hasSize(2);
        assertThat(setup.get("unit").asText()).isEqualTo("lb");
    }

    @Test
    void deletingTheAccountDeletesTheSets() throws Exception {
        User u = newUser();
        logSet(u, TODAY, "goblet_squat", 0, 20.0, 8).andExpect(status().isOk());
        Long profileId = profileOf(u).getId();
        mockMvc.perform(delete("/api/account").with(as(u))).andExpect(status().isOk());
        assertThat(setRepository.findAll().stream().filter(s -> s.getProfile().getId().equals(profileId))).isEmpty();
    }

    // ------------------------------------------------------------------ helpers

    /** The most recent of these weekdays, no later than today, so it is within the logging window. */
    private static LocalDate lastTrainingDay(Set<DayOfWeek> days) {
        LocalDate d = TODAY;
        while (!days.contains(d.getDayOfWeek())) {
            d = d.minusDays(1);
        }
        return d;
    }

    private static boolean hasHarder(String id) {
        return com.yxw1268.fyp.service.training.ExerciseLibrary.get(id).harder() != null;
    }

    private static JsonNode weighted(JsonNode day) {
        for (JsonNode e : day.get("exercises")) {
            if ("weight".equals(e.get("load").asText())) {
                return e;
            }
        }
        throw new AssertionError("no weighted exercise in " + day);
    }

    private static JsonNode find(JsonNode day, String id) {
        for (JsonNode e : day.get("exercises")) {
            if (id.equals(e.get("id").asText())) {
                return e;
            }
        }
        throw new AssertionError(id + " not in " + day);
    }

    private User newUser() throws Exception {
        String email = RandomStringUtils.randomAlphabetic(10).toLowerCase() + "@example.com";
        User u = new User();
        u.setLogin(email);
        u.setEmail(email);
        u.setFirstName("Kai");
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
            .goal(Goal.MAINTAIN)
            .dietPref(DietPref.BALANCED)
            .metabolicProfile(MetabolicProfile.PROFILE_1)
            .createdAt(Instant.now());
        profile.setUser(u);
        userProfileRepository.saveAndFlush(profile);
        when(mlServiceClient.mealPlan(any())).thenReturn(Map.of("weeklyMealPlan", new HashMap<>(), "status", "ok"));
        mockMvc.perform(post("/api/plans/generate").with(as(u))).andExpect(status().isOk());
        return u;
    }

    private UserProfile profileOf(User u) {
        return userProfileRepository.findOneByUserLogin(u.getLogin()).orElseThrow();
    }

    private ResultActions logSet(User u, LocalDate date, String exerciseId, int index, Double weightKg, int reps) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("localDate", date.toString());
        body.put("exerciseId", exerciseId);
        body.put("setIndex", index);
        body.put("weightKg", weightKg);
        body.put("reps", reps);
        return send(u, "/api/training/sets", body);
    }

        private JsonNode read(User u, String path) throws Exception {
        return om.readTree(mockMvc.perform(get(path).with(as(u))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private JsonNode json(ResultActions result) throws Exception {
        return om.readTree(result.andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private static RequestPostProcessor as(User u) {
        return user(u.getLogin()).authorities(() -> AuthoritiesConstants.USER);
    }

    private ResultActions send(User u, String path, Object body) throws Exception {
        return mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsBytes(body)).with(as(u)));
    }

    private ResultActions putJson(User u, String path, Object body) throws Exception {
        return mockMvc.perform(
            put(path)
                .contentType(MediaType.APPLICATION_JSON)
                .content(om.writeValueAsBytes(body))
                .with(as(u))
        );
    }
}
