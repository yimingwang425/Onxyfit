package com.yxw1268.fyp.web.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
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

/** The health notice, weight loss switched off where it could harm, and consent before any model call. */
@AutoConfigureMockMvc
@IntegrationTest
class SafetyIT {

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

    private User newUser() throws Exception {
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
            .goal(Goal.LOSE)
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

    private void put(User u, Map<String, Object> body) throws Exception {
        mockMvc
            .perform(
                org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/safety")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(om.writeValueAsBytes(body))
                    .with(as(u))
            )
            .andExpect(status().isOk());
    }

    @Test
    void nothingReachesTheModelBeforeTheUserAgrees() throws Exception {
        User u = newUser();
        for (String[] call : new String[][] {
            { "/api/order/read", "{\"text\":\"a noodle shop\"}" },
            { "/api/food-log/estimate", "{\"text\":\"two eggs\"}" },
            { "/api/coach/message", "{\"text\":\"hi\"}" },
        }) {
            mockMvc
                .perform(post(call[0]).contentType(MediaType.APPLICATION_JSON).content(call[1]).with(as(u)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("ai_consent_required"));
        }
        // the plan's numbers and training need no model
        mockMvc
            .perform(post("/api/plans/generate").with(as(u)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.caloriesKcal").isNumber())
            .andExpect(jsonPath("$.mealStatus").value("consent"));
        verifyNoInteractions(mlServiceClient);
    }

    @Test
    void consentTurnsItOnAndCanBeWithdrawn() throws Exception {
        User u = newUser();
        when(mlServiceClient.menuRead(any(), any(), anyString())).thenReturn(Map.of("isMenu", false, "dishes", List.of()));
        put(u, Map.of("aiConsent", true));
        mockMvc.perform(get("/api/safety").with(as(u))).andExpect(jsonPath("$.aiConsentAt").isNotEmpty()).andExpect(jsonPath("$.noticeAt").isEmpty());
        read(u).andExpect(status().isOk());
        put(u, Map.of("aiConsent", false));
        read(u).andExpect(status().isForbidden());
    }

    private org.springframework.test.web.servlet.ResultActions read(User u) throws Exception {
        return mockMvc.perform(post("/api/order/read").contentType(MediaType.APPLICATION_JSON).content("{\"text\":\"a noodle shop\"}").with(as(u)));
    }

    @Test
    void theHealthAnswerTurnsWeightLossOffAndSaysWhy() throws Exception {
        User u = newUser();
        int cut = calories(u);
        put(u, Map.of("care", true));
        mockMvc
            .perform(get("/api/safety").with(as(u)))
            .andExpect(jsonPath("$.noticeAt").isNotEmpty())
            .andExpect(jsonPath("$.weightLossOff").value("CARE"));
        assertThat(calories(u)).isGreaterThan(cut + 200);
    }

    private int calories(User u) throws Exception {
        String json = mockMvc.perform(post("/api/plans/generate").with(as(u))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return om.readTree(json).get("caloriesKcal").asInt();
    }

    @Test
    void aProfileUpdateCannotGrantConsentClearTheNoticeOrGoUnderSixteen() throws Exception {
        User u = newUser();
        put(u, Map.of("care", true));
        Long id = userProfileRepository.findOneByUserLogin(u.getLogin()).orElseThrow().getId();
        Map<String, Object> dto = new HashMap<>(
            Map.of("id", id, "age", 17, "heightCm", 170, "weightKg", 70, "activityLevel", "MODERATE", "goal", "LOSE", "dietPref", "BALANCED")
        );
        dto.put("metabolicProfile", "PROFILE_1");
        dto.put("aiConsentAt", "2026-01-01T00:00:00Z");
        dto.put("careMode", false);
        update(u, id, dto).andExpect(status().isOk());
        UserProfile saved = userProfileRepository.findOneByUserLogin(u.getLogin()).orElseThrow();
        assertThat(saved.getAiConsentAt()).isNull();
        assertThat(saved.getCareMode()).isTrue();
        dto.put("age", 15);
        update(u, id, dto).andExpect(status().isBadRequest());
    }

    private org.springframework.test.web.servlet.ResultActions update(User u, Long id, Map<String, Object> dto) throws Exception {
        return mockMvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/user-profiles/{id}", id)
                .contentType(MediaType.APPLICATION_JSON)
                .content(om.writeValueAsBytes(dto))
                .with(as(u))
        );
    }
}
