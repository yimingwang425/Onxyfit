package com.yxw1268.fyp.web.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yxw1268.fyp.IntegrationTest;
import com.yxw1268.fyp.domain.AiFeedback;
import com.yxw1268.fyp.domain.User;
import com.yxw1268.fyp.domain.UserProfile;
import com.yxw1268.fyp.domain.enumeration.ActivityLevel;
import com.yxw1268.fyp.domain.enumeration.AiSignal;
import com.yxw1268.fyp.domain.enumeration.DietPref;
import com.yxw1268.fyp.domain.enumeration.Goal;
import com.yxw1268.fyp.domain.enumeration.MetabolicProfile;
import com.yxw1268.fyp.repository.AiFeedbackRepository;
import com.yxw1268.fyp.repository.UserProfileRepository;
import com.yxw1268.fyp.repository.UserRepository;
import com.yxw1268.fyp.security.AuthoritiesConstants;
import com.yxw1268.fyp.service.MlServiceClient;
import com.yxw1268.fyp.service.UserService;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.commons.lang3.RandomStringUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * Ratings of AI output, and the admin view that rolls them up.
 */
@AutoConfigureMockMvc
@IntegrationTest
class AiFeedbackIT {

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
    private AiFeedbackRepository aiFeedbackRepository;

    @MockBean
    private MlServiceClient mlServiceClient;

    private final List<String> createdLogins = new ArrayList<>();

    @AfterEach
    void cleanup() {
        for (String login : createdLogins) {
            userProfileRepository
                .findOneByUserLogin(login)
                .ifPresent(profile -> {
                    aiFeedbackRepository.deleteAll(feedbackOf(profile.getId()));
                    userProfileRepository.delete(profile);
                });
            userService.deleteUser(login);
        }
        createdLogins.clear();
    }

    private User userWithProfile() {
        String email = RandomStringUtils.randomAlphabetic(10).toLowerCase() + "@example.com";
        User u = new User();
        u.setLogin(email);
        u.setEmail(email);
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
        return u;
    }

    private static RequestPostProcessor as(User u) {
        return user(u.getLogin()).authorities(() -> AuthoritiesConstants.USER);
    }

    private List<AiFeedback> feedbackOf(Long profileId) {
        return aiFeedbackRepository.findAll().stream().filter(f -> f.getProfile().getId().equals(profileId)).toList();
    }

    private List<AiFeedback> feedbackOf(User u) {
        return feedbackOf(userProfileRepository.findOneByUserLogin(u.getLogin()).orElseThrow().getId());
    }

    private int rate(User u, Map<String, Object> body) throws Exception {
        return mockMvc
            .perform(post("/api/ai-feedback").contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsBytes(body)).with(as(u)))
            .andReturn()
            .getResponse()
            .getStatus();
    }

    private static Map<String, Object> rating(String feature, String signal, String reason) {
        Map<String, Object> body = new HashMap<>();
        body.put("feature", feature);
        body.put("signal", signal);
        body.put("reason", reason);
        body.put("subject", "Rice and Bean Bowl");
        body.put("planId", 42);
        body.put("ref", "3:dinner");
        body.put("traceId", "0b7e2f0a-1111-4222-8333-444455556666");
        return body;
    }

    @Test
    void aThumbsDownIsSavedWithItsReasonAndTrace() throws Exception {
        User alice = userWithProfile();
        assertThat(rate(alice, rating("MEAL_PLAN", "DOWN", "TOO_COMPLEX"))).isEqualTo(204);

        assertThat(feedbackOf(alice)).singleElement().satisfies(f -> {
            assertThat(f.getSignal()).isEqualTo(AiSignal.DOWN);
            assertThat(f.getReason()).isEqualTo("TOO_COMPLEX");
            assertThat(f.getRef()).isEqualTo("3:dinner");
            assertThat(f.getTraceId()).isEqualTo("0b7e2f0a-1111-4222-8333-444455556666");
        });
    }

    @Test
    void theAppCannotFakeProposalOutcomesOrInventReasons() throws Exception {
        User alice = userWithProfile();
        assertThat(rate(alice, rating("MEAL_SWAP", "ACCEPTED", null))).isEqualTo(400);
        assertThat(rate(alice, rating("MEAL_PLAN", "DOWN", "BECAUSE"))).isEqualTo(400);
        assertThat(feedbackOf(alice)).isEmpty();

        // a reason only belongs to a thumbs down
        assertThat(rate(alice, rating("MEAL_PLAN", "UP", "TOO_COMPLEX"))).isEqualTo(204);
        assertThat(feedbackOf(alice)).singleElement().satisfies(f -> assertThat(f.getReason()).isNull());
    }

    @Test
    void ratingNeedsLogin() throws Exception {
        mockMvc
            .perform(post("/api/ai-feedback").contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsBytes(rating("MEAL_PLAN", "UP", null))))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void onlyAdminsSeeTheQualityViewWhichRollsUpRatesAndReasons() throws Exception {
        User alice = userWithProfile();
        rate(alice, rating("MEAL_PLAN", "UP", null));
        rate(alice, rating("MEAL_PLAN", "DOWN", "RESTRICTION"));
        rate(alice, rating("MEAL_PLAN", "DOWN", "TOO_COMPLEX"));
        rate(alice, rating("MEAL_PLAN", "DOWN", "TOO_COMPLEX"));
        when(mlServiceClient.metrics()).thenReturn(Map.of("model", "test-model"));

        mockMvc.perform(get("/api/admin/ai-quality").with(as(alice))).andExpect(status().isForbidden());

        var body = om.readTree(
            mockMvc
                .perform(get("/api/admin/ai-quality").with(user("admin").authorities(() -> AuthoritiesConstants.ADMIN)))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString()
        );
        var meals = body.get("feedback").get("features").get("MEAL_PLAN");
        // other tests may have left feedback in the shared database, so check what this test added at least
        assertThat(meals.get("up").asLong()).isGreaterThanOrEqualTo(1);
        assertThat(meals.get("downReasons").get("TOO_COMPLEX").asLong()).isGreaterThanOrEqualTo(2);
        assertThat(meals.get("downReasons").get("RESTRICTION").asLong()).isGreaterThanOrEqualTo(1);
        assertThat(body.get("mealService").get("model").asText()).isEqualTo("test-model");
    }

    @Test
    void deletingTheAccountDeletesTheFeedback() throws Exception {
        User alice = userWithProfile();
        rate(alice, rating("MEAL_PLAN", "UP", null));
        Long profileId = userProfileRepository.findOneByUserLogin(alice.getLogin()).orElseThrow().getId();

        mockMvc.perform(delete("/api/account").with(as(alice))).andExpect(status().isOk());

        assertThat(feedbackOf(profileId)).isEmpty();
        assertThat(userRepository.findOneByLogin(alice.getLogin())).isEmpty();
        createdLogins.remove(alice.getLogin());
    }
}
