package com.yxw1268.fyp.web.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yxw1268.fyp.IntegrationTest;
import com.yxw1268.fyp.domain.AgentToken;
import com.yxw1268.fyp.domain.Authority;
import com.yxw1268.fyp.domain.FoodLog;
import com.yxw1268.fyp.domain.OtpRecord;
import com.yxw1268.fyp.domain.SupportMessage;
import com.yxw1268.fyp.domain.SupportThread;
import com.yxw1268.fyp.domain.User;
import com.yxw1268.fyp.domain.UserProfile;
import com.yxw1268.fyp.repository.UserProfileRepository;
import com.yxw1268.fyp.repository.UserRepository;
import com.yxw1268.fyp.service.DataExportService;
import com.yxw1268.fyp.service.OtpService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.metamodel.EntityType;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Collectors;
import org.apache.commons.lang3.RandomStringUtils;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

/** Consent before any health data is stored, and the user's copy of what we hold. */
@AutoConfigureMockMvc
@IntegrationTest
@Transactional
class PrivacyIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper om;

    @Autowired
    private EntityManager em;

    @Autowired
    private UserProfileRepository profiles;

    @Autowired
    private UserRepository users;

    @Autowired
    private OtpService otpService;

    private User newUser() {
        String email = RandomStringUtils.randomAlphabetic(10).toLowerCase() + "@example.com";
        User u = new User();
        u.setLogin(email);
        u.setEmail(email);
        u.setPassword(RandomStringUtils.randomAlphanumeric(60));
        u.setActivated(true);
        u.setLangKey("en");
        em.persist(u);
        em.flush();
        return u;
    }

    private ResultActions create(User u, String consent) throws Exception {
        Map<String, Object> body = new HashMap<>(
            Map.of(
                "age", 30, "heightCm", 170, "weightKg", 70, "activityLevel", "MODERATE", "goal", "MAINTAIN",
                "dietPref", "BALANCED", "metabolicProfile", "PROFILE_1"
            )
        );
        if (consent != null) body.put("healthConsent", consent);
        return mockMvc.perform(
            post("/api/user-profiles").with(user(u.getLogin())).contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsBytes(body))
        );
    }

    private JsonNode safety(User u, Map<String, Object> change) throws Exception {
        String body = mockMvc
            .perform(put("/api/safety").with(user(u.getLogin())).contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsBytes(change)))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
        return om.readTree(body);
    }

    @Test
    void noHealthDataIsStoredBeforeTheUserAgrees() throws Exception {
        User u = newUser();
        create(u, null).andExpect(status().isForbidden());
        create(u, " ").andExpect(status().isForbidden());
        assertThat(profiles.findOneByUserLogin(u.getLogin())).isEmpty();

        create(u, "1").andExpect(status().isCreated()).andExpect(jsonPath("$.healthConsent").doesNotExist());
        UserProfile stored = profiles.findOneByUserLogin(u.getLogin()).orElseThrow();
        assertThat(stored.getPrivacyVersion()).isEqualTo("1");
        assertThat(stored.getHealthConsentAt()).isNotNull();
        // agreeing to that is not agreeing to the AI
        assertThat(stored.getAiConsentAt()).isNull();
    }

    @Test
    void aProfileUpdateKeepsTheConsentAndANewPolicyIsAgreedToByItself() throws Exception {
        User u = newUser();
        create(u, "1").andExpect(status().isCreated());
        create(u, null).andExpect(status().isOk());
        assertThat(profiles.findOneByUserLogin(u.getLogin()).orElseThrow().getPrivacyVersion()).isEqualTo("1");

        JsonNode after = safety(u, Map.of("healthConsent", "2"));
        assertThat(after.get("privacyVersion").asText()).isEqualTo("2");
        assertThat(after.get("aiConsentAt").isNull()).isTrue();
        assertThat(after.get("noticeAt").isNull()).isTrue();
    }

    @Test
    void registeringNeedsTheTermsAndKeepsWhichOnes() throws Exception {
        String email = RandomStringUtils.randomAlphabetic(10).toLowerCase() + "@example.com";
        Map<String, Object> body = new HashMap<>(Map.of("login", email, "email", email, "password", "long-enough", "langKey", "zh"));
        body.put("tempToken", otpService.issueToken(email, OtpService.Purpose.REGISTER_TOKEN, Duration.ofMinutes(5)));
        register(body).andExpect(status().isBadRequest());
        body.put("termsVersion", "1");
        register(body).andExpect(status().isCreated());
        User u = users.findOneByLogin(email).orElseThrow();
        assertThat(u.getTermsVersion()).isEqualTo("1");
        assertThat(u.getTermsAcceptedAt()).isNotNull();
        assertThat(u.getLangKey()).isEqualTo("zh");

        create(u, "1").andExpect(status().isCreated());
        JsonNode after = safety(u, Map.of("terms", "2"));
        assertThat(after.get("termsVersion").asText()).isEqualTo("2");
        // agreeing to new terms is not agreeing to a new privacy policy
        assertThat(after.get("privacyVersion").asText()).isEqualTo("1");
    }

    private ResultActions register(Map<String, Object> body) throws Exception {
        return mockMvc.perform(post("/api/register").contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsBytes(body)));
    }

    @Test
    void theExportHasTheUsersOwnDataAndNoSecrets() throws Exception {
        User u = newUser();
        User other = newUser();
        create(u, "1").andExpect(status().isCreated());
        create(other, "1").andExpect(status().isCreated());
        food(u, "Beef noodles");
        food(other, "Somebody else's lunch");
        AgentToken token = new AgentToken();
        token.setUser(u);
        token.setName("Laptop");
        token.setTokenHash("f".repeat(64));
        token.setHint("ab12");
        token.setCreatedAt(Instant.now());
        em.persist(token);
        SupportThread thread = new SupportThread();
        thread.setUser(u);
        thread.setLastMessageAt(Instant.now());
        em.persist(thread);
        SupportMessage message = new SupportMessage();
        message.setThread(thread);
        message.setContent("My plan is empty");
        message.setCreatedAt(Instant.now());
        em.persist(message);
        em.flush();
        em.clear();

        String body = mockMvc
            .perform(get("/api/account/export").with(user(u.getLogin())))
            .andExpect(status().isOk())
            .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("onyxfit-data-")))
            .andReturn()
            .getResponse()
            .getContentAsString();
        JsonNode out = om.readTree(body);
        assertThat(out.at("/User/0/email").asText()).isEqualTo(u.getEmail());
        assertThat(out.at("/UserProfile/0/weightKg").asDouble()).isEqualTo(70);
        assertThat(out.at("/FoodLog/0/title").asText()).isEqualTo("Beef noodles");
        // JSON columns are readable, not escaped strings
        assertThat(out.at("/FoodLog/0/itemsJson/0/name").asText()).isEqualTo("noodles");
        assertThat(out.at("/AgentToken/0/name").asText()).isEqualTo("Laptop");
        assertThat(out.at("/SupportMessage/0/content").asText()).isEqualTo("My plan is empty");
        assertThat(body).doesNotContain(u.getPassword(), "f".repeat(64), "Somebody else", other.getEmail());
        mockMvc.perform(get("/api/account/export")).andExpect(status().isUnauthorized());
    }

    /** A new kind of record has to be exported, or be named here with the reason it isn't. */
    @Test
    void everyKindOfRecordIsExported() {
        Map<String, Object> out = new DataExportService(em, om).export("nobody");
        assertThat(em.getMetamodel().getEntities().stream().map(EntityType::getJavaType)
                .filter(type -> type.getPackageName().equals(User.class.getPackageName()))
                .map(Class::getSimpleName)
                .collect(Collectors.toSet()))
            .filteredOn(name -> !out.containsKey(name))
            // roles; one-time codes, gone within a day
            .containsExactlyInAnyOrder(Authority.class.getSimpleName(), OtpRecord.class.getSimpleName());
    }

    private void food(User u, String title) {
        FoodLog f = new FoodLog();
        f.setProfile(profiles.findOneByUserLogin(u.getLogin()).orElseThrow());
        f.setLogDate(LocalDate.now());
        f.setSlot("lunch");
        f.setTitle(title);
        f.setSource("text");
        f.setItemsJson("[{\"name\":\"noodles\"}]");
        f.setKcal(600);
        f.setProteinG(20.0);
        f.setCarbG(80.0);
        f.setFatG(15.0);
        f.setCreatedAt(Instant.now());
        em.persist(f);
    }
}
