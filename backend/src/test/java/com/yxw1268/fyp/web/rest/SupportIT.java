package com.yxw1268.fyp.web.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yxw1268.fyp.IntegrationTest;
import com.yxw1268.fyp.domain.SupportThread;
import com.yxw1268.fyp.domain.User;
import com.yxw1268.fyp.repository.SupportThreadRepository;
import com.yxw1268.fyp.repository.UserRepository;
import com.yxw1268.fyp.security.AuthoritiesConstants;
import com.yxw1268.fyp.service.AdminService;
import com.yxw1268.fyp.service.ResendMailClient;
import com.yxw1268.fyp.service.UserService;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.apache.commons.lang3.RandomStringUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** Customer support from both sides, and who may see the admin console. */
@AutoConfigureMockMvc
@IntegrationTest
@TestPropertySource(properties = "app.support.email=staff@example.com")
class SupportIT {

    private static final RequestPostProcessor STAFF = user("boss@example.com").authorities(() -> AuthoritiesConstants.ADMIN);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper om;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private SupportThreadRepository threads;

    @Autowired
    private UserService userService;

    @Autowired
    private AdminService adminService;

    @MockBean
    private ResendMailClient mail;

    private final List<String> logins = new ArrayList<>();

    @AfterEach
    void cleanup() {
        logins.forEach(userService::deleteUser);
    }

    private String newUser() {
        String email = RandomStringUtils.randomAlphabetic(10).toLowerCase() + "@example.com";
        User u = new User();
        u.setLogin(email);
        u.setEmail(email);
        u.setPassword(RandomStringUtils.randomAlphanumeric(60));
        u.setActivated(true);
        u.setLangKey("en");
        userRepository.saveAndFlush(u);
        logins.add(email);
        return email;
    }

    private static RequestPostProcessor as(String login) {
        return user(login).authorities(() -> AuthoritiesConstants.USER);
    }

    private ResultActions write(String login, String text) throws Exception {
        return mockMvc.perform(
            post("/api/support").with(as(login)).contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsBytes(Map.of("text", text, "client", "zh · 3.1.1 <b>")))
        );
    }

    private ResultActions reply(Long id, String text) throws Exception {
        return mockMvc.perform(
            post("/api/admin/support/{id}/reply", id).with(STAFF).contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsBytes(Map.of("text", text)))
        );
    }

    private Long idOf(String login) {
        return threads.findOneByUserLogin(login).orElseThrow().getId();
    }

    private void away(String login) {
        SupportThread t = threads.findOneByUserLogin(login).orElseThrow();
        t.setUserSeenAt(Instant.now().minusSeconds(600));
        threads.saveAndFlush(t);
    }

    @Test
    void aQuestionIsAnsweredAndClosedAndCanBeReopened() throws Exception {
        String anna = newUser();
        mockMvc.perform(get("/api/support").with(as(anna))).andExpect(status().isOk()).andExpect(jsonPath("$.messages", hasSize(0)));
        write(anna, " 计划没更新 \uD83D\uDE00 ").andExpect(status().isOk()).andExpect(jsonPath("$.messages[0].text").value("计划没更新 \uD83D\uDE00"));
        write(anna, "在吗").andExpect(status().isOk());
        // one email for however many messages are waiting, without what they say
        verify(mail, times(1)).send(eq("staff@example.com"), anyString(), argThat(html -> !html.contains("计划")));

        Long id = idOf(anna);
        String mine = "$[?(@.login == '" + anna + "')]";
        mockMvc.perform(get("/api/admin/support").with(STAFF)).andExpect(jsonPath(mine + ".unread").value(2)).andExpect(jsonPath(mine + ".waiting").value(true));
        mockMvc
            .perform(get("/api/admin/support/{id}", id).with(STAFF))
            .andExpect(jsonPath("$.messages", hasSize(2)))
            .andExpect(jsonPath("$.client").value("zh · 3.1.1 b"))
            .andExpect(jsonPath("$.thread.unread").value(0));

        // looking at the page: no email. Away: one.
        reply(id, "在看了").andExpect(status().isOk());
        verify(mail, never()).send(eq(anna), any(), any());
        mockMvc.perform(get("/api/support/unread").with(as(anna))).andExpect(jsonPath("$.unread").value(1));
        mockMvc.perform(get("/api/support").with(as(anna))).andExpect(jsonPath("$.messages[2].staff").value(true));
        mockMvc.perform(get("/api/support/unread").with(as(anna))).andExpect(jsonPath("$.unread").value(0));
        away(anna);
        reply(id, "好了，再试试").andExpect(status().isOk());
        reply(id, "有问题再找我").andExpect(status().isOk());
        verify(mail, times(1)).send(eq(anna), anyString(), argThat(html -> !html.contains("试试")));

        mockMvc
            .perform(put("/api/admin/support/{id}", id).with(STAFF).contentType(MediaType.APPLICATION_JSON).content("{\"closed\":true}"))
            .andExpect(jsonPath("$.thread.closed").value(true));
        mockMvc.perform(get("/api/admin/support").with(STAFF)).andExpect(jsonPath("$[*].login", not(hasItem(anna))));
        mockMvc.perform(get("/api/admin/support?closed=true").with(STAFF)).andExpect(jsonPath("$[*].login", hasItem(anna)));
        write(anna, "还是不行").andExpect(status().isOk());
        mockMvc.perform(get("/api/admin/support").with(STAFF)).andExpect(jsonPath("$[*].login", hasItem(anna)));
    }

    @Test
    void everyoneSeesOnlyTheirOwnAndTheConsoleIsForAdministrators() throws Exception {
        String anna = newUser();
        String ben = newUser();
        write(anna, "secret").andExpect(status().isOk());
        mockMvc.perform(get("/api/support").with(as(ben))).andExpect(jsonPath("$.messages", hasSize(0)));
        Long id = idOf(anna);
        for (String url : List.of("/api/admin/support", "/api/admin/support/" + id, "/api/admin/overview")) {
            mockMvc.perform(get(url).with(as(ben))).andExpect(status().isForbidden());
            mockMvc.perform(get(url)).andExpect(status().isUnauthorized());
            mockMvc.perform(get(url).with(STAFF)).andExpect(status().isOk());
        }
        mockMvc
            .perform(post("/api/admin/support/{id}/reply", id).with(as(ben)).contentType(MediaType.APPLICATION_JSON).content("{\"text\":\"x\"}"))
            .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/support")).andExpect(status().isUnauthorized());
        reply(-1L, "x").andExpect(status().isNotFound());
    }

    @Test
    void messagesAreLimitedAndGoWithTheAccount() throws Exception {
        String anna = newUser();
        write(anna, "  ").andExpect(status().isBadRequest());
        write(anna, "x".repeat(1001)).andExpect(status().isBadRequest());
        for (int i = 0; i < 50; i++) write(anna, "hi " + i).andExpect(status().isOk());
        write(anna, "one more").andExpect(status().isTooManyRequests());
        Long id = idOf(anna);
        userService.deleteUser(anna);
        assertThat(threads.findById(id)).isEmpty();
    }

    @Test
    void administratorsAreNamedByLoginNotByAnEditableEmail() {
        String anna = newUser();
        String ben = newUser();
        User b = userRepository.findOneByLogin(ben).orElseThrow();
        b.setEmail("owner@example.com");
        userRepository.saveAndFlush(b);
        ReflectionTestUtils.invokeMethod(adminService, "grantAdmins", List.of("owner@example.com", " " + anna.toUpperCase(), ""));
        assertThat(rolesOf(anna)).contains(AuthoritiesConstants.ADMIN);
        assertThat(rolesOf(ben)).doesNotContain(AuthoritiesConstants.ADMIN);
    }

    private List<String> rolesOf(String login) {
        return userRepository.findOneWithAuthoritiesByLogin(login).orElseThrow().getAuthorities().stream().map(a -> a.getName()).toList();
    }
}
