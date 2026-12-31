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
import com.yxw1268.fyp.domain.Subscription;
import com.yxw1268.fyp.domain.User;
import com.yxw1268.fyp.domain.UserProfile;
import com.yxw1268.fyp.domain.enumeration.ActivityLevel;
import com.yxw1268.fyp.domain.enumeration.DietPref;
import com.yxw1268.fyp.domain.enumeration.Goal;
import com.yxw1268.fyp.domain.enumeration.MetabolicProfile;
import com.yxw1268.fyp.repository.AgentTokenRepository;
import com.yxw1268.fyp.repository.AiFeedbackRepository;
import com.yxw1268.fyp.repository.CoachActionRepository;
import com.yxw1268.fyp.repository.PlanRepository;
import com.yxw1268.fyp.repository.ProgressLogRepository;
import com.yxw1268.fyp.repository.SubscriptionRepository;
import com.yxw1268.fyp.repository.UserProfileRepository;
import com.yxw1268.fyp.repository.UserRepository;
import com.yxw1268.fyp.repository.WorkoutSetRepository;
import com.yxw1268.fyp.security.AuthoritiesConstants;
import com.yxw1268.fyp.service.MlServiceClient;
import com.yxw1268.fyp.service.UserService;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Duration;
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

/** OnyxFit as an MCP server: personal access tokens, the JSON-RPC endpoint and its tools. */
@AutoConfigureMockMvc
@IntegrationTest
class McpIT {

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
    private CoachActionRepository actionRepository;

    @Autowired
    private SubscriptionRepository subscriptionRepository;

    @Autowired
    private AgentTokenRepository tokenRepository;

    @Autowired
    private AiFeedbackRepository aiFeedbackRepository;

    @Autowired
    private UserService userService;

    @MockBean
    private MlServiceClient mlServiceClient;

    private final List<String> createdLogins = new ArrayList<>();
    private int rpcId = 1;

    @AfterEach
    void cleanup() {
        for (String login : createdLogins) {
            userProfileRepository
                .findOneByUserLogin(login)
                .ifPresent(profile -> {
                    Long id = profile.getId();
                    setRepository.deleteAll(setRepository.findAll().stream().filter(s -> s.getProfile().getId().equals(id)).toList());
                    aiFeedbackRepository.deleteAll(aiFeedbackRepository.findAll().stream().filter(f -> f.getProfile().getId().equals(id)).toList());
                    actionRepository.deleteAll(actionRepository.findAll().stream().filter(a -> a.getProfile().getId().equals(id)).toList());
                    progressLogRepository.deleteAll(progressLogRepository.findAll().stream().filter(l -> l.getProfile().getId().equals(id)).toList());
                    planRepository.deleteAll(planRepository.findAll().stream().filter(p -> p.getProfile().getId().equals(id)).toList());
                    userProfileRepository.delete(profile);
                });
            userService.deleteUser(login);
        }
        createdLogins.clear();
    }

    // ------------------------------------------------------------------ tokens

    @Test
    void tokensAreShownOnceListedByHintAndRevocable() throws Exception {
        User u = newUser();
        JsonNode created = json(send(u, "/api/agent-tokens", Map.of("name", "Claude Desktop")), 201);
        String value = created.get("value").asText();
        assertThat(value).startsWith("ofx_").hasSize(44);
        assertThat(created.get("token").get("hint").asText()).isEqualTo(value.substring(40));

        JsonNode list = read(u, "/api/agent-tokens");
        assertThat(list.size()).isEqualTo(1);
        assertThat(list.get(0).get("name").asText()).isEqualTo("Claude Desktop");
        assertThat(list.get(0).has("value")).isFalse();
        assertThat(om.writeValueAsString(list)).doesNotContain(value);
        // only a hash is stored
        assertThat(tokenRepository.findAll().stream().map(t -> t.getTokenHash())).doesNotContain(value);

        assertThat(rpc(value, "ping", Map.of()).get("result").isObject()).isTrue();
        mockMvc.perform(delete("/api/agent-tokens/" + list.get(0).get("id").asLong()).with(as(u))).andExpect(status().isNoContent());
        mcp(value, Map.of("jsonrpc", "2.0", "id", 1, "method", "ping")).andExpect(status().isUnauthorized());
    }

    @Test
    void atMostFiveTokensAndOnlyYourOwnCanBeRevoked() throws Exception {
        User u = newUser();
        User other = newUser();
        for (int i = 0; i < 5; i++) {
            send(u, "/api/agent-tokens", Map.of("name", "t" + i)).andExpect(status().isCreated());
        }
        send(u, "/api/agent-tokens", Map.of("name", "sixth")).andExpect(status().isConflict());
        send(u, "/api/agent-tokens", Map.of("name", "x".repeat(41))).andExpect(status().isBadRequest());
        long id = read(u, "/api/agent-tokens").get(0).get("id").asLong();
        mockMvc.perform(delete("/api/agent-tokens/" + id).with(as(other))).andExpect(status().isNotFound());
    }

    @Test
    void theEndpointTakesAccessTokensOnlyAndTheyWorkNowhereElse() throws Exception {
        User u = newUser();
        String token = token(u);
        Map<String, Object> ping = Map.of("jsonrpc", "2.0", "id", 1, "method", "ping");
        // no token, a made-up one, and an app session are all turned away
        mockMvc.perform(post("/api/mcp").contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsBytes(ping))).andExpect(status().isUnauthorized());
        mcp("ofx_" + "a".repeat(40), ping).andExpect(status().isUnauthorized());
        mockMvc
            .perform(post("/api/mcp").contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsBytes(ping)).with(as(u)))
            .andExpect(status().isUnauthorized());
        // the token does not open the rest of the API
        mockMvc.perform(get("/api/account").header("Authorization", "Bearer " + token)).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/agent-tokens").header("Authorization", "Bearer " + token)).andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------------ protocol

    @Test
    void initializeListAndNotifications() throws Exception {
        User u = newUser();
        String token = token(u);
        JsonNode init = rpc(token, "initialize", Map.of("protocolVersion", "2025-03-26", "capabilities", Map.of(), "clientInfo", Map.of("name", "test", "version", "1")));
        assertThat(init.get("result").get("protocolVersion").asText()).isEqualTo("2025-03-26");
        assertThat(init.get("result").get("serverInfo").get("name").asText()).isEqualTo("onyxfit");
        assertThat(init.get("result").get("capabilities").has("tools")).isTrue();
        assertThat(init.get("result").get("instructions").asText()).contains("confirm_change");
        assertThat(rpc(token, "initialize", Map.of("protocolVersion", "1999-01-01")).get("result").get("protocolVersion").asText()).isEqualTo("2025-06-18");

        mcp(token, Map.of("jsonrpc", "2.0", "method", "notifications/initialized")).andExpect(status().isAccepted());

        JsonNode tools = rpc(token, "tools/list", Map.of()).get("result").get("tools");
        List<String> names = new ArrayList<>();
        tools.forEach(t -> {
            names.add(t.get("name").asText());
            assertThat(t.get("inputSchema").get("type").asText()).isEqualTo("object");
            assertThat(t.get("description").asText()).isNotBlank();
        });
        assertThat(names).contains("get_today", "log_food", "log_sets", "finish_workout", "adjust_today", "confirm_change", "undo_change");
        assertThat(names).doesNotContain("open_page", "reply");
        assertThat(names).hasSize(21);

        assertThat(rpc(token, "resources/list", Map.of()).get("error").get("code").asInt()).isEqualTo(-32601);
        JsonNode unknown = call(token, "launch_rocket", Map.of());
        assertThat(unknown.get("isError").asBoolean()).isTrue();
        mockMvc.perform(get("/api/mcp").header("Authorization", "Bearer " + token)).andExpect(status().isMethodNotAllowed());
    }

    // ------------------------------------------------------------------ tools

    @Test
    void readingTodayAndTheProfile() throws Exception {
        User u = newUser();
        String token = token(u);
        JsonNode today = call(token, "get_today", Map.of());
        assertThat(today.get("isError").asBoolean()).isFalse();
        assertThat(today.get("structuredContent").isObject()).isTrue();
        assertThat(today.get("content").get(0).get("type").asText()).isEqualTo("text");

        JsonNode profile = call(token, "get_profile", Map.of()).get("structuredContent");
        assertThat(profile.get("latestWeightKg").asDouble()).isEqualTo(80.0);
        assertThat(profile.get("notes").isArray()).isTrue();
    }

    @Test
    void aWeightInPoundsIsLoggedInKilogramsAndCanBeUndone() throws Exception {
        User u = newUser();
        String token = token(u);
        JsonNode logged = call(token, "log_checkin", Map.of("weight", 174, "weightUnit", "lb", "mood", "tired"));
        assertThat(logged.get("isError").asBoolean()).as(logged.toString()).isFalse();
        long changeId = logged.get("structuredContent").get("changeId").asLong();
        UserProfile profile = userProfileRepository.findOneByUserLogin(u.getLogin()).orElseThrow();
        assertThat(
            progressLogRepository.findAll().stream().filter(l -> l.getProfile().getId().equals(profile.getId())).findFirst().orElseThrow().getWeightKg().doubleValue()
        ).isEqualTo(78.9);

        JsonNode undone = call(token, "undo_change", Map.of("changeId", changeId));
        assertThat(undone.get("structuredContent").get("ok").asBoolean()).isTrue();

        // a date in the future is refused before anything is written
        JsonNode future = call(token, "log_checkin", Map.of("date", LocalDate.now(ZoneOffset.UTC).plusDays(3).toString(), "weight", 80));
        assertThat(future.get("isError").asBoolean()).isTrue();
    }

    @Test
    void proposalsChangeNothingUntilConfirmed() throws Exception {
        User u = newUser();
        String token = token(u);
        putJson(u, "/api/training/setup", Map.of("days", 3)).andExpect(status().isOk());
        LocalDate day = trainingDayNearToday();

        JsonNode proposal = call(token, "adjust_today", Map.of("avoid", "knee", "localDate", day.toString()));
        JsonNode content = proposal.get("structuredContent");
        assertThat(content.get("awaitingConfirmation").asBoolean()).as(proposal.toString()).isTrue();
        long changeId = content.get("changeId").asLong();
        assertThat(read(u, "/api/training/day?date=" + day).get("adjust").isNull()).isTrue();

        JsonNode confirmed = call(token, "confirm_change", Map.of("changeId", changeId));
        assertThat(confirmed.get("structuredContent").get("ok").asBoolean()).as(confirmed.toString()).isTrue();
        assertThat(read(u, "/api/training/day?date=" + day).get("adjust").get("avoid").asText()).isEqualTo("knee");

        // confirming twice does nothing more
        assertThat(call(token, "confirm_change", Map.of("changeId", changeId)).get("isError").asBoolean()).isTrue();
    }

    @Test
    void theFreePlanSparesAJointButDoesNotRebuildTheDay() throws Exception {
        User u = newUser();
        String token = token(u);
        putJson(u, "/api/training/setup", Map.of("days", 3)).andExpect(status().isOk());
        endTrial(u);
        LocalDate day = trainingDayNearToday();

        JsonNode shorter = call(token, "adjust_today", Map.of("minutes", 25, "localDate", day.toString()));
        assertThat(shorter.get("isError").asBoolean()).isTrue();
        assertThat(shorter.get("content").get(0).get("text").asText()).contains("Pro");
        assertThat(call(token, "rebalance_today", Map.of()).get("isError").asBoolean()).isTrue();

        JsonNode spare = call(token, "adjust_today", Map.of("avoid", "knee", "localDate", day.toString()));
        assertThat(spare.get("structuredContent").get("awaitingConfirmation").asBoolean()).as(spare.toString()).isTrue();
    }

    @Test
    void setsLoggedThroughTheAssistantCountForNextTime() throws Exception {
        User u = newUser();
        String token = token(u);
        putJson(u, "/api/training/setup", Map.of("days", 3)).andExpect(status().isOk());
        LocalDate day = trainingDayNearToday();
        JsonNode first = read(u, "/api/training/day?date=" + day).get("exercises").get(0);
        String name = first.get("name").get("en").asText();

        Map<String, Object> set = new LinkedHashMap<>();
        set.put("weight", 88);
        set.put("weightUnit", "lb");
        set.put("reps", 8);
        JsonNode logged = call(token, "log_sets", Map.of("exercise", name, "sets", List.of(set, set), "localDate", day.toString()));
        assertThat(logged.get("isError").asBoolean()).as(logged.toString()).isFalse();
        assertThat(logged.get("structuredContent").get("logged").size()).isEqualTo(2);
        // a second call adds to them rather than overwriting
        call(token, "log_sets", Map.of("exercise", first.get("id").asText(), "sets", List.of(set), "localDate", day.toString()));
        UserProfile profile = userProfileRepository.findOneByUserLogin(u.getLogin()).orElseThrow();
        assertThat(setRepository.findByProfileIdAndLogDateOrderByIdAsc(profile.getId(), day)).hasSize(3);
        assertThat(setRepository.findByProfileIdAndLogDateOrderByIdAsc(profile.getId(), day).get(0).getWeightKg()).isEqualTo(39.916);

        JsonNode summary = call(token, "finish_workout", Map.of("localDate", day.toString())).get("structuredContent");
        assertThat(summary.get("sets").asInt()).isEqualTo(3);
        assertThat(summary.get("nextTime").size()).isPositive();

        assertThat(call(token, "log_sets", Map.of("exercise", "moon_walk", "sets", List.of(set))).get("isError").asBoolean()).isTrue();
    }

    @Test
    void deletingTheAccountDeletesItsTokens() throws Exception {
        User u = newUser();
        token(u);
        Long userId = u.getId();
        cleanup();
        assertThat(tokenRepository.findAll().stream().filter(t -> t.getUser().getId().equals(userId))).isEmpty();
    }

    // ------------------------------------------------------------------ helpers

    private static LocalDate trainingDayNearToday() {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        Set<DayOfWeek> training = Set.of(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY);
        for (int d : new int[] { 0, -1, 1 }) {
            if (training.contains(today.plusDays(d).getDayOfWeek())) {
                return today.plusDays(d);
            }
        }
        throw new AssertionError("no training day within a day of today");
    }

    private String token(User u) throws Exception {
        return json(send(u, "/api/agent-tokens", Map.of("name", "test")), 201).get("value").asText();
    }

    private void endTrial(User u) throws Exception {
        read(u, "/api/billing");
        Subscription s = subscriptionRepository.findOneByUserLogin(u.getLogin()).orElseThrow();
        s.setTrialEndsAt(Instant.now().minus(Duration.ofHours(1)));
        subscriptionRepository.saveAndFlush(s);
    }

    private ResultActions mcp(String token, Object body) throws Exception {
        return mockMvc.perform(
            post("/api/mcp").header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsBytes(body))
        );
    }

    private JsonNode rpc(String token, String method, Object params) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("jsonrpc", "2.0");
        body.put("id", rpcId++);
        body.put("method", method);
        body.put("params", params);
        JsonNode answer = om.readTree(mcp(token, body).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(answer.get("jsonrpc").asText()).isEqualTo("2.0");
        return answer;
    }

    private JsonNode call(String token, String tool, Map<String, Object> args) throws Exception {
        JsonNode answer = rpc(token, "tools/call", Map.of("name", tool, "arguments", args));
        assertThat(answer.has("result")).as(answer.toString()).isTrue();
        return answer.get("result");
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
        profile.setAiConsentAt(java.time.Instant.now());
        profile.setUser(u);
        userProfileRepository.saveAndFlush(profile);
        when(mlServiceClient.mealPlan(any(), any())).thenReturn(Map.of("weeklyMealPlan", new HashMap<>(), "status", "ok"));
        mockMvc.perform(post("/api/plans/generate").with(as(u))).andExpect(status().isOk());
        return u;
    }

    private JsonNode read(User u, String path) throws Exception {
        return om.readTree(mockMvc.perform(get(path).with(as(u))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private JsonNode json(ResultActions result, int status) throws Exception {
        return om.readTree(result.andExpect(status().is(status)).andReturn().getResponse().getContentAsString());
    }

    private static RequestPostProcessor as(User u) {
        return user(u.getLogin()).authorities(() -> AuthoritiesConstants.USER);
    }

    private ResultActions send(User u, String path, Object body) throws Exception {
        return mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsBytes(body)).with(as(u)));
    }

    private ResultActions putJson(User u, String path, Object body) throws Exception {
        return mockMvc.perform(put(path).contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsBytes(body)).with(as(u)));
    }
}
