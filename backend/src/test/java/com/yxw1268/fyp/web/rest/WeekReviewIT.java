package com.yxw1268.fyp.web.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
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
import com.yxw1268.fyp.domain.CoachNote;
import com.yxw1268.fyp.domain.FoodLog;
import com.yxw1268.fyp.domain.Plan;
import com.yxw1268.fyp.domain.ProgressLog;
import com.yxw1268.fyp.domain.User;
import com.yxw1268.fyp.domain.UserProfile;
import com.yxw1268.fyp.domain.enumeration.ActivityLevel;
import com.yxw1268.fyp.domain.enumeration.DietPref;
import com.yxw1268.fyp.domain.enumeration.Goal;
import com.yxw1268.fyp.domain.enumeration.MetabolicProfile;
import com.yxw1268.fyp.repository.CoachNoteRepository;
import com.yxw1268.fyp.repository.FoodLogRepository;
import com.yxw1268.fyp.repository.PlanRepository;
import com.yxw1268.fyp.repository.ProgressLogRepository;
import com.yxw1268.fyp.repository.UserProfileRepository;
import com.yxw1268.fyp.repository.UserRepository;
import com.yxw1268.fyp.repository.WeeklyReviewRepository;
import com.yxw1268.fyp.security.AuthoritiesConstants;
import com.yxw1268.fyp.service.MlServiceClient;
import com.yxw1268.fyp.service.PlanService;
import com.yxw1268.fyp.service.WeekReviewService;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.apache.commons.lang3.RandomStringUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** The weekly review over real rows: what it reads, what the user chooses, and what the model is sent. */
@AutoConfigureMockMvc
@IntegrationTest
class WeekReviewIT {

    private static final LocalDate TODAY = LocalDate.now(ZoneOffset.UTC);
    /** The Sunday this week started on. */
    private static final LocalDate SUNDAY = TODAY.minusDays(TODAY.getDayOfWeek().getValue() % 7);

    @Autowired
    private ObjectMapper om;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private UserProfileRepository profiles;

    @Autowired
    private PlanRepository plans;

    @Autowired
    private ProgressLogRepository logs;

    @Autowired
    private FoodLogRepository foods;

    @Autowired
    private CoachNoteRepository coachNotes;

    @Autowired
    private WeeklyReviewRepository reviews;

    @Autowired
    private PlanService planService;

    @Autowired
    private WeekReviewService service;

    @MockBean
    private MlServiceClient ml;

    private String login;
    private UserProfile profile;

    @BeforeEach
    void createUser() {
        login = RandomStringUtils.randomAlphabetic(10).toLowerCase() + "@example.com";
        User u = new User();
        u.setLogin(login);
        u.setEmail(login);
        u.setPassword(RandomStringUtils.randomAlphanumeric(60));
        u.setActivated(true);
        u.setLangKey("en");
        u = userRepository.saveAndFlush(u);
        profile = new UserProfile()
            .age(30)
            .heightCm(new BigDecimal(178))
            .weightKg(new BigDecimal(80))
            .activityLevel(ActivityLevel.MODERATE)
            .goal(Goal.LOSE)
            .dietPref(DietPref.BALANCED)
            .metabolicProfile(MetabolicProfile.PROFILE_1)
            .createdAt(Instant.now());
        profile.setAiConsentAt(Instant.now());
        profile.setUser(u);
        profile = profiles.saveAndFlush(profile);
    }

    @AfterEach
    void deleteUser() throws Exception {
        // deleting the account is what a user would do, and has to take the reviews with it
        mockMvc.perform(delete("/api/account").with(me())).andExpect(status().isOk());
        assertThat(reviews.findAll()).noneMatch(r -> r.getProfile().getId().equals(profile.getId()));
    }

    private RequestPostProcessor me() {
        return user(login).authorities(new org.springframework.security.core.authority.SimpleGrantedAuthority(AuthoritiesConstants.USER));
    }

    private JsonNode review() throws Exception {
        return json(mockMvc.perform(get("/api/review").param("date", TODAY.toString()).with(me())).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private JsonNode json(String body) throws Exception {
        return om.readTree(body);
    }

    /** A plan that started on the given day. */
    private void planSince(LocalDate start) {
        planService.generatePlanForProfile(profile);
        Plan plan = plans.findFirstByProfileIdOrderByCreatedAtDesc(profile.getId()).orElseThrow();
        plan.setCreatedAt(start.atTime(1, 0).toInstant(ZoneOffset.UTC));
        plans.saveAndFlush(plan);
    }

    private void log(LocalDate date, Double kg, boolean trained) {
        ProgressLog l = new ProgressLog();
        l.setProfile(profile);
        l.setLogDate(date);
        l.setWeightKg(kg == null ? null : BigDecimal.valueOf(kg));
        l.setCompletedWorkout(trained);
        l.setCreatedAt(Instant.now());
        logs.saveAndFlush(l);
    }

    private void ate(LocalDate date, int kcal, double protein) {
        for (String slot : new String[] { "lunch", "dinner" }) {
            FoodLog f = new FoodLog();
            f.setProfile(profile);
            f.setLogDate(date);
            f.setSlot(slot);
            f.setTitle("secret stew");
            f.setSource("TEXT");
            f.setItemsJson("[]");
            f.setKcal(kcal / 2);
            f.setProteinG(protein / 2);
            f.setCarbG(10.0);
            f.setFatG(10.0);
            f.setCreatedAt(Instant.now());
            foods.saveAndFlush(f);
        }
    }

    @Test
    void someoneWhoStartedThisWeekHasNothingToLookBackOn() throws Exception {
        assertThat(review().get("available").asBoolean()).isFalse();
        planSince(SUNDAY);
        assertThat(review().get("available").asBoolean()).isFalse();
        mockMvc
            .perform(put("/api/review/focus").with(me()).contentType(MediaType.APPLICATION_JSON).content("{\"kind\":\"sessions\"}"))
            .andExpect(status().isBadRequest());
    }

    @Test
    void thereIsSomethingToOpenOnceAWeekIsLoggedAndUntilAFocusIsPicked() throws Exception {
        assertThat(service.worthOpening(login, SUNDAY)).isFalse();
        planSince(SUNDAY.minusDays(14));
        assertThat(service.worthOpening(login, SUNDAY)).isFalse();
        log(SUNDAY.minusDays(6), 80.0, true);
        assertThat(service.worthOpening(login, SUNDAY)).isTrue();
        String kind = review().at("/review/options/0/kind").asText();
        mockMvc
            .perform(put("/api/review/focus").with(me()).contentType(MediaType.APPLICATION_JSON).content("{\"localDate\":\"" + TODAY + "\",\"kind\":\"" + kind + "\"}"))
            .andExpect(status().isOk());
        assertThat(service.worthOpening(login, SUNDAY)).isFalse();
    }

    @Test
    void theWeekIsReadFromThePlanThatWasInForce() throws Exception {
        planSince(SUNDAY.minusDays(7));
        JsonNode old = json(plans.findFirstByProfileIdOrderByCreatedAtDesc(profile.getId()).orElseThrow().getDetailsJson());
        int planned = old.get("sessionsPerWeek").asInt();
        int target = old.get("days").get(1).get("calories").asInt();
        ate(SUNDAY.minusDays(6), target, 60);
        ate(SUNDAY.minusDays(5), target, 60);
        ate(SUNDAY.minusDays(4), target, 60);
        log(SUNDAY.minusDays(6), 80.0, true);
        // the weekly run: a new plan, which the user then changes to two days
        planService.regenerateWeekly(profile);
        Plan now = plans.findFirstByProfileIdOrderByCreatedAtDesc(profile.getId()).orElseThrow();
        now.setCreatedAt(SUNDAY.atTime(0, 1).toInstant(ZoneOffset.UTC));
        plans.saveAndFlush(now);
        mockMvc
            .perform(put("/api/training/setup").with(me()).contentType(MediaType.APPLICATION_JSON).content("{\"days\":2}"))
            .andExpect(status().isOk());

        JsonNode view = review();
        assertThat(view.get("available").asBoolean()).isTrue();
        JsonNode r = view.get("review");
        assertThat(r.get("from").asText()).isEqualTo(SUNDAY.minusDays(7).toString());
        assertThat(r.get("verdict").asText()).isEqualTo("early");
        assertThat(r.get("week").get("planned").asInt()).isEqualTo(planned).isNotEqualTo(2);
        assertThat(r.get("week").get("trained").asInt()).isEqualTo(1);
        assertThat(r.get("week").get("foodDays").asInt()).isEqualTo(3);
        assertThat(r.get("week").get("weighIns").asInt()).isEqualTo(1);
        assertThat(r.get("findings").findValuesAsText("code")).contains("protein_low");
        assertThat(view.get("plan").get("sessionsBefore").asInt()).isEqualTo(planned);
        assertThat(view.get("plan").get("sessionsNow").asInt()).isEqualTo(2);
        assertThat(view.get("days")).hasSize(7);
        assertThat(view.get("days").get(1).get("trained").asBoolean()).isTrue();
        assertThat(view.get("days").get(1).get("food").asBoolean()).isTrue();
    }

    @Test
    void theChosenFocusIsFollowedAndReportedTheWeekAfter() throws Exception {
        planSince(SUNDAY.minusDays(14));
        log(SUNDAY.minusDays(6), null, true);
        JsonNode first = review();
        assertThat(first.get("review").get("options").get(0).get("kind").asText()).isEqualTo("sessions");
        assertThat(first.get("review").get("options").get(0).get("target").asInt()).isEqualTo(2);
        assertThat(first.get("focus").isNull()).isTrue();

        String body = om.writeValueAsString(Map.of("localDate", TODAY.toString(), "kind", "sessions"));
        mockMvc
            .perform(put("/api/review/focus").with(me()).contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.focus.kind").value("sessions"))
            .andExpect(jsonPath("$.focus.done").value(0));
        log(TODAY, null, true);
        assertThat(review().get("focus").get("done").asInt()).isEqualTo(1);

        // a week later this week is the one looked back on
        com.yxw1268.fyp.domain.WeeklyReview row = reviews.findByProfileIdAndWeekStart(profile.getId(), SUNDAY).orElseThrow();
        row.setWeekStart(SUNDAY.minusDays(7));
        reviews.saveAndFlush(row);
        JsonNode last = review().get("review").get("last");
        assertThat(last.get("kind").asText()).isEqualTo("sessions");
        assertThat(last.get("done").asInt()).isEqualTo(1);
        assertThat(last.get("target").asInt()).isEqualTo(2);

        for (String bad : new String[] { "{\"kind\":\"starve\"}", "{\"kind\":\"waist\"}" }) {
            mockMvc.perform(put("/api/review/focus").with(me()).contentType(MediaType.APPLICATION_JSON).content(bad)).andExpect(status().isBadRequest());
        }
        mockMvc
            .perform(put("/api/review/focus").with(me()).contentType(MediaType.APPLICATION_JSON).content("{\"kind\":null}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.focus").isEmpty());
    }

    private CoachNote note(String content) {
        CoachNote n = new CoachNote();
        n.setProfile(profile);
        n.setContent(content);
        n.setCategory("SCHEDULE");
        n.setCreatedAt(Instant.now());
        return coachNotes.saveAndFlush(n);
    }

    /** Six weeks of food, well over target at weekends. */
    private void overAtWeekends() throws Exception {
        planSince(SUNDAY.minusDays(42));
        JsonNode days = json(plans.findFirstByProfileIdOrderByCreatedAtDesc(profile.getId()).orElseThrow().getDetailsJson()).get("days");
        for (LocalDate d = SUNDAY.minusDays(42); d.isBefore(SUNDAY); d = d.plusDays(1)) {
            int index = d.getDayOfWeek().getValue() % 7;
            ate(d, days.get(index).get("calories").asInt() + (index % 6 == 0 ? 700 : 0) + d.getDayOfMonth() * 2, 140);
        }
    }

    private org.springframework.test.web.servlet.ResultActions ask() throws Exception {
        return mockMvc.perform(post("/api/review/link").with(me()).contentType(MediaType.APPLICATION_JSON).content("{}"));
    }

    @Test
    void theModelOnlySaysWhichNoteFitsAPattern() throws Exception {
        overAtWeekends();
        assertThat(review().get("review").get("findings").findValuesAsText("code")).contains("weekend_over");
        assertThat(review().get("linkOpen").asBoolean()).isFalse(); // no notes yet
        note("Prefers dumbbells");
        CoachNote dinners = note("Family dinner every Sunday");
        assertThat(review().get("linkOpen").asBoolean()).isTrue();
        when(ml.reviewLink(any(), any())).thenReturn(Map.of("link", Map.of("note", 1, "pattern", 0)));
        ask().andExpect(jsonPath("$.link.code").value("weekend_over")).andExpect(jsonPath("$.link.note").value("Family dinner every Sunday"));
        ask().andExpect(jsonPath("$.link.code").value("weekend_over"));
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> sent = ArgumentCaptor.forClass(Map.class);
        verify(ml, times(1)).reviewLink(any(), sent.capture());
        assertThat(sent.getValue()).isEqualTo(
            Map.of("patterns", List.of(Map.of("code", "weekend_over")), "userNotes", List.of("Prefers dumbbells", "Family dinner every Sunday"))
        );

        // a note the user deletes is gone from the review too
        coachNotes.delete(dinners);
        assertThat(review().get("link").isNull()).isTrue();
        // "nothing fits" is an answer: it isn't asked for again
        java.util.Map<String, Object> none = new java.util.HashMap<>();
        none.put("link", null);
        org.mockito.Mockito.doReturn(none).when(ml).reviewLink(any(), any());
        ask().andExpect(jsonPath("$.link").isEmpty()).andExpect(jsonPath("$.linkOpen").value(false));
        ask();
        verify(ml, times(2)).reviewLink(any(), any());
        // ... and a failure can be tried again, but not for ever
        note("Works late on Fridays");
        when(ml.reviewLink(any(), any())).thenThrow(new IllegalStateException("down"));
        org.mockito.Mockito.clearInvocations(ml);
        for (int i = 0; i < 6; i++) {
            ask().andExpect(status().isOk()).andExpect(jsonPath("$.link").isEmpty());
        }
        verify(ml, times(2)).reviewLink(any(), any());
    }

    @Test
    void withoutConsentTheReviewStandsAndNothingIsSent() throws Exception {
        overAtWeekends();
        note("Family dinner every Sunday");
        profile.setAiConsentAt(null);
        profiles.saveAndFlush(profile);
        assertThat(review().get("available").asBoolean()).isTrue();
        assertThat(review().get("linkOpen").asBoolean()).isFalse();
        ask().andExpect(status().is4xxClientError());
        verify(ml, never()).reviewLink(any(), any());
    }
}
