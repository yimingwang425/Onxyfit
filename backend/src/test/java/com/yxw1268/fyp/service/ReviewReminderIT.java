package com.yxw1268.fyp.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.yxw1268.fyp.IntegrationTest;
import com.yxw1268.fyp.domain.ReviewReminder;
import com.yxw1268.fyp.domain.User;
import com.yxw1268.fyp.repository.ReviewReminderRepository;
import com.yxw1268.fyp.repository.UserRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import org.apache.commons.lang3.RandomStringUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** The Sunday email: who gets it, when, only once, and how it is turned off. */
@AutoConfigureMockMvc
@IntegrationTest
@TestPropertySource(properties = "app.public-api-url=https://api.test")
class ReviewReminderIT {

    private static final LocalDate SUNDAY = LocalDate.of(2027, 1, 10);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository users;

    @Autowired
    private ReviewReminderRepository reminders;

    @Autowired
    private ReviewReminderService service;

    @SpyBean
    private WeekReviewService reviews;

    @MockBean
    private ResendMailClient mail;

    private String login;

    @BeforeEach
    void createUser() {
        login = RandomStringUtils.randomAlphabetic(10).toLowerCase() + "@example.com";
        User u = new User();
        u.setLogin(login);
        u.setEmail(login);
        u.setPassword(RandomStringUtils.randomAlphanumeric(60));
        u.setActivated(true);
        u.setLangKey("en");
        users.saveAndFlush(u);
        doReturn(true).when(reviews).worthOpening(anyString(), any());
        when(mail.send(anyString(), anyString(), anyString(), anyMap(), anyString())).thenReturn(true);
    }

    @AfterEach
    void deleteUser() throws Exception {
        mockMvc.perform(delete("/api/account").with(user(login))).andExpect(status().isOk());
        assertThat(reminders.findAll()).isEmpty();
    }

    private void on(int hour, String zone, String now) {
        service.turnOn(login, hour, zone, Instant.parse(now));
    }

    private void verifySent(int n) {
        verify(mail, times(n)).send(eq(login), anyString(), anyString(), anyMap(), anyString());
        clearInvocations(mail);
    }

    private void tick(String now) {
        service.sendDue(Instant.parse(now));
    }

    @Test
    void goesOutAtTheHourWhereTheUserIsAndOnlyOnce() {
        on(10, "Asia/Shanghai", "2027-01-05T00:00:00Z");
        tick("2027-01-10T01:50:00Z"); // 9:50 am
        verifySent(0);
        tick("2027-01-10T02:00:00Z");
        verifySent(1);
        tick("2027-01-10T02:10:00Z");
        verifySent(0);
        tick("2027-01-17T02:00:00Z");
        verifySent(1);
    }

    @Test
    void knowsWhoseSundayItIs() {
        on(9, "Pacific/Auckland", "2027-01-05T00:00:00Z"); // UTC+13 in January
        tick("2027-01-09T20:00:00Z"); // Saturday in UTC, Sunday 9 am there
        verifySent(1);

        on(21, "America/Los_Angeles", "2027-01-12T00:00:00Z");
        tick("2027-01-17T21:00:00Z"); // 1 pm there
        verifySent(0);
        tick("2027-01-18T05:00:00Z"); // Monday in UTC, Sunday 9 pm there
        verifySent(1);
    }

    @Test
    void aMissedHourIsMadeUpForSoonAfterButNotAtNight() {
        on(10, "Europe/London", "2027-01-05T00:00:00Z");
        tick("2027-01-10T13:00:00Z");
        verifySent(0);
        tick("2027-01-17T12:50:00Z");
        verifySent(1);
    }

    @Test
    void aFailedSendIsTriedAgainWithTheSameKey() {
        on(10, "UTC", "2027-01-05T00:00:00Z");
        when(mail.send(anyString(), anyString(), anyString(), anyMap(), anyString())).thenReturn(false, true);
        tick("2027-01-10T10:00:00Z");
        tick("2027-01-10T10:10:00Z");
        tick("2027-01-10T10:20:00Z");
        ArgumentCaptor<String> key = ArgumentCaptor.forClass(String.class);
        verify(mail, times(2)).send(eq(login), anyString(), anyString(), anyMap(), key.capture());
        assertThat(key.getAllValues().get(0)).isEqualTo(key.getAllValues().get(1)).endsWith("-" + SUNDAY);
    }

    @Test
    void staysQuietWhenThereIsNothingToOpen() {
        on(10, "UTC", "2027-01-05T00:00:00Z");
        doReturn(false).when(reviews).worthOpening(login, SUNDAY);
        tick("2027-01-10T10:00:00Z");
        verifySent(0);
    }

    @Test
    void oneBrokenReviewDoesNotStopTheRest() {
        on(10, "UTC", "2027-01-05T00:00:00Z");
        doThrow(new IllegalStateException("broken")).when(reviews).worthOpening(login, SUNDAY);
        tick("2027-01-10T10:00:00Z");
        tick("2027-01-10T10:10:00Z");
        verify(reviews, times(1)).worthOpening(login, SUNDAY);
        verifySent(0);
    }

    @Test
    void turningItOnAfterTheHourWaitsForNextSunday() {
        on(10, "UTC", "2027-01-10T11:00:00Z");
        tick("2027-01-10T11:10:00Z");
        verifySent(0);
        tick("2027-01-17T10:00:00Z");
        verifySent(1);
    }

    @Test
    void theEmailSaysNothingAboutTheUserAndCanBeTurnedOffWithoutSigningIn() throws Exception {
        on(10, "UTC", "2027-01-05T00:00:00Z");
        String token = reminders.findOneByUserLogin(login).map(ReviewReminder::getOffToken).orElseThrow();
        tick("2027-01-10T10:00:00Z");
        ArgumentCaptor<String> html = ArgumentCaptor.forClass(String.class);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> headers = ArgumentCaptor.forClass(Map.class);
        verify(mail).send(eq(login), eq("Your weekly review is ready"), html.capture(), headers.capture(), anyString());
        assertThat(html.getValue()).contains("/review\"", "/reminder-off/" + token).doesNotContain(login);
        assertThat(headers.getValue())
            .containsEntry("List-Unsubscribe", "<https://api.test/api/review/reminder/off?token=" + token + ">")
            .containsEntry("List-Unsubscribe-Post", "List-Unsubscribe=One-Click");

        // opening the link, as mail scanners do, changes nothing
        mockMvc.perform(get("/api/review/reminder/off").param("token", token)).andExpect(status().is4xxClientError());
        assertThat(reminders.findOneByUserLogin(login)).isPresent();
        mockMvc
            .perform(
                post("/api/review/reminder/off?token=" + token)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .content("List-Unsubscribe=One-Click")
            )
            .andExpect(status().isNoContent());
        assertThat(reminders.findOneByUserLogin(login)).isEmpty();
        mockMvc.perform(post("/api/review/reminder/off?token=unknown")).andExpect(status().isNoContent());
    }

    @Test
    void theUserTurnsItOnMovesItAndTurnsItOff() throws Exception {
        mockMvc
            .perform(get("/api/review/reminder").with(user(login)))
            .andExpect(jsonPath("$.on").value(false))
            .andExpect(jsonPath("$.email").value(login));
        put("{\"hour\":10,\"zone\":\"Asia/Singapore\"}", 200);
        put("{\"hour\":18,\"zone\":\"Asia/Singapore\"}", 200);
        put("{\"hour\":3,\"zone\":\"Asia/Singapore\"}", 400);
        put("{\"hour\":10,\"zone\":\"Mars/Base\"}", 400);
        put("{\"zone\":\"UTC\"}", 400);
        mockMvc
            .perform(get("/api/review/reminder").with(user(login)))
            .andExpect(jsonPath("$.on").value(true))
            .andExpect(jsonPath("$.hour").value(18))
            .andExpect(jsonPath("$.offToken").doesNotExist());
        mockMvc
            .perform(get("/api/account/export").with(user(login)))
            .andExpect(jsonPath("$.ReviewReminder[0].hour").value(18))
            .andExpect(jsonPath("$.ReviewReminder[0].offToken").doesNotExist());
        mockMvc.perform(delete("/api/review/reminder").with(user(login))).andExpect(jsonPath("$.on").value(false));
        mockMvc.perform(get("/api/review/reminder")).andExpect(status().isUnauthorized());
        verify(mail, never()).send(anyString(), anyString(), anyString(), anyMap(), anyString());
    }

    private void put(String body, int status) throws Exception {
        mockMvc
            .perform(
                org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/review/reminder")
                    .with(user(login))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body)
            )
            .andExpect(status().is(status));
    }
}
