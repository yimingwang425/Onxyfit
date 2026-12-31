package com.yxw1268.fyp.web.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yxw1268.fyp.IntegrationTest;
import com.yxw1268.fyp.domain.Squad;
import com.yxw1268.fyp.domain.User;
import com.yxw1268.fyp.domain.UserProfile;
import com.yxw1268.fyp.domain.enumeration.ActivityLevel;
import com.yxw1268.fyp.domain.enumeration.DietPref;
import com.yxw1268.fyp.domain.enumeration.Goal;
import com.yxw1268.fyp.domain.enumeration.MetabolicProfile;
import com.yxw1268.fyp.repository.SquadMessageRepository;
import com.yxw1268.fyp.repository.SquadRepository;
import com.yxw1268.fyp.repository.UserProfileRepository;
import com.yxw1268.fyp.repository.UserRepository;
import com.yxw1268.fyp.repository.WorkoutSetRepository;
import com.yxw1268.fyp.security.AuthoritiesConstants;
import com.yxw1268.fyp.service.DataExportService;
import com.yxw1268.fyp.service.MlServiceClient;
import com.yxw1268.fyp.service.UserService;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import org.apache.commons.lang3.RandomStringUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.support.TransactionTemplate;

/** The training squad's chats, with the agents replaced by scripted rounds. */
@AutoConfigureMockMvc
@IntegrationTest
@TestPropertySource(properties = "app.squad.pro-messages-per-day=5")
class SquadIT {

    private static final Map<String, Object> SILENCE = Map.of("beats", List.of(), "more", false, "memory", Map.of());

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper om;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private UserProfileRepository profiles;

    @Autowired
    private SquadRepository squads;

    @Autowired
    private SquadMessageRepository messages;

    @Autowired
    private WorkoutSetRepository sets;

    @Autowired
    private UserService userService;

    @Autowired
    private DataExportService export;

    @Autowired
    private TransactionTemplate tx;

    @MockBean
    private MlServiceClient ml;

    private final List<String> logins = new ArrayList<>();
    /** Every body sent to the agents, copied as it was then. */
    private final List<JsonNode> sent = new CopyOnWriteArrayList<>();
    private final List<Object> rounds = new CopyOnWriteArrayList<>();

    @BeforeEach
    void agents() {
        when(ml.squadStep(any(), any(), anyString())).thenAnswer(call -> {
            sent.add(om.valueToTree(call.getArgument(1)));
            Object next = rounds.isEmpty() ? SILENCE : rounds.remove(0);
            if (next instanceof RuntimeException e) throw e;
            return next;
        });
        when(ml.squadDraw(any(), any(), anyString())).thenReturn(Map.of("steps", List.of(Map.of("who", "juno", "do", "bow"))));
    }

    @AfterEach
    void cleanup() {
        logins.forEach(login -> {
            settle(login);
            tx.executeWithoutResult(s -> profiles.findOneByUserLogin(login).ifPresent(p -> sets.deleteAllByProfileId(p.getId())));
            profiles.findOneByUserLogin(login).ifPresent(profiles::delete);
            userService.deleteUser(login);
        });
    }

    private String newUser(Integer age, boolean consent) {
        String email = RandomStringUtils.randomAlphabetic(10).toLowerCase() + "@example.com";
        User u = new User();
        u.setLogin(email);
        u.setEmail(email);
        u.setPassword(RandomStringUtils.randomAlphanumeric(60));
        u.setActivated(true);
        u.setLangKey("en");
        u = userRepository.saveAndFlush(u);
        UserProfile p = new UserProfile()
            .age(age)
            .heightCm(new BigDecimal(170))
            .weightKg(new BigDecimal(70))
            .activityLevel(ActivityLevel.MODERATE)
            .goal(Goal.LOSE)
            .dietPref(DietPref.BALANCED)
            .metabolicProfile(MetabolicProfile.PROFILE_1)
            .createdAt(Instant.now());
        if (consent) p.setAiConsentAt(Instant.now());
        p.setUser(u);
        profiles.saveAndFlush(p);
        logins.add(email);
        return email;
    }

    private static RequestPostProcessor as(String login) {
        return user(login).authorities(() -> AuthoritiesConstants.USER);
    }

    private ResultActions send(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request, String login, Object body) throws Exception {
        return mockMvc.perform(request.with(as(login)).contentType(MediaType.APPLICATION_JSON).content(om.writeValueAsBytes(body)));
    }

    private JsonNode read(ResultActions r) throws Exception {
        return om.readTree(r.andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private JsonNode chat(String login, String thread) throws Exception {
        return read(mockMvc.perform(get("/api/squad/threads/" + thread).with(as(login))));
    }

    private Squad settle(String login) {
        for (int i = 0; i < 200; i++) {
            Squad s = squads.findOneByUserLogin(login).orElse(null);
            if (s == null || s.getBusyThread() == null && i > 3) return s;
            try {
                Thread.sleep(25);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        }
        Map<String, Object> threads = new HashMap<>();
        Thread.getAllStackTraces().forEach((t, at) -> {
            if (t.getName().startsWith("squad")) threads.put(t.getName(), List.of(at).stream().limit(40).toList());
        });
        throw new AssertionError("still talking: " + threads);
    }

    private String withSquad() throws Exception {
        String login = newUser(30, true);
        read(send(post("/api/squad"), login, Map.of("partners", List.of("juno", "kai"), "zone", "Asia/Shanghai", "trainHour", 19)));
        settle(login);
        sent.clear();
        return login;
    }

    private static Map<String, Object> beat(String who, String say, String... more) {
        Map<String, Object> b = new HashMap<>(Map.of("who", who, "form", "act", "say", say));
        for (int i = 0; i < more.length; i += 2) b.put(more[i], more[i + 1]);
        return b;
    }

    private static Map<String, Object> round(boolean more, Object... beats) {
        return Map.of("beats", List.of(beats), "more", more, "memory", Map.of("round", beats.length));
    }

    @Test
    void adultsWhoAgreedToAiMayHaveOneAndItGreetsThem() throws Exception {
        Map<String, Object> juno = Map.of("partners", List.of("juno"), "zone", "Asia/Shanghai");
        send(post("/api/squad"), newUser(17, true), juno).andExpect(status().isForbidden());
        assertThat(send(post("/api/squad"), newUser(30, false), juno).andReturn().getResponse().getStatus()).isBetween(400, 499);
        verify(ml, never()).squadStep(any(), any(), anyString());

        String login = newUser(30, true);
        mockMvc.perform(get("/api/squad").with(as(login))).andExpect(status().isNoContent());
        for (List<String> bad : List.of(List.<String>of(), List.of("milo", "kai", "noa"), List.of("coach"))) {
            send(post("/api/squad"), login, Map.of("partners", bad)).andExpect(status().isBadRequest());
        }
        rounds.add(round(true, beat("juno", "Ta-da!")));
        rounds.add(round(false, beat("kai", "Hm.")));
        read(send(post("/api/squad"), login, Map.of("partners", List.of("juno", "kai"), "zone", "nowhere")));
        settle(login);
        assertThat(sent).allMatch(b -> "hello".equals(b.get("kind").asText()));
        assertThat(sent.get(1).get("since").asInt()).isEqualTo(1);
        JsonNode view = read(mockMvc.perform(get("/api/squad").with(as(login))));
        assertThat(view.get("threads").get(0).get("unread").asInt()).isEqualTo(2);
        assertThat(chat(login, "group").get("messages")).extracting(m -> m.get("text").asText()).containsExactly("Ta-da!", "Hm.");
        assertThat(read(mockMvc.perform(get("/api/squad/unread").with(as(login)))).get("unread").asInt()).isZero();
        send(post("/api/squad"), login, juno).andExpect(status().isConflict());
    }

    @Test
    void answersArriveOneByOneWithThePictureAfterTheWords() throws Exception {
        String login = withSquad();
        rounds.add(round(true, beat("juno", "Watch this.", "stage", "对着镜子鞠躬")));
        rounds.add(round(false, beat("kai", "Seen better.")));
        JsonNode first = read(send(post("/api/squad/threads/group"), login, Map.of("text", " hi team ")));
        assertThat(first.get("messages").get(0).get("text").asText()).isEqualTo("hi team");
        settle(login);
        JsonNode chat = chat(login, "group");
        for (int i = 0; i < 100 && chat.get("messages").get(1).get("payload").has("drawing"); i++) {
            Thread.sleep(25);
            chat = chat(login, "group");
        }
        assertThat(chat.get("messages")).extracting(m -> m.get("who").asText()).containsExactly("user", "juno", "kai");
        assertThat(chat.get("messages").get(0).get("read").asBoolean()).isTrue();
        JsonNode juno = chat.get("messages").get(1).get("payload");
        assertThat(juno.get("steps").get(0).get("do").asText()).isEqualTo("bow");
        assertThat(juno.has("drawing")).isFalse();
        assertThat(sent.get(0).get("room")).extracting(m -> m.get("say").asText()).containsExactly("hi team");
        assertThat(sent.get(0).get("since").asInt()).isEqualTo(1);
        assertThat(sent.get(1).get("since").asInt()).isEqualTo(2);
    }

    @Test
    void aPrivateChatIsWithOnePartnerAndKeepsToItself() throws Exception {
        String login = withSquad();
        rounds.add(round(false, beat("kai", "Mm.")));
        send(post("/api/squad/threads/kai"), login, Map.of("text", "between us")).andExpect(status().isOk());
        settle(login);
        assertThat(sent.get(0).get("kind").asText()).isEqualTo("direct");
        assertThat(sent.get(0).get("with").asText()).isEqualTo("kai");
        send(post("/api/squad/threads/group"), login, Map.of("text", "hello all")).andExpect(status().isOk());
        settle(login);
        assertThat(sent.get(1).get("room").toString()).doesNotContain("between us");
        send(post("/api/squad/threads/milo"), login, Map.of("text", "hi")).andExpect(status().isNotFound());
    }

    @Test
    void aMessageThatMeansDangerGetsTheCardAndNeverReachesThePartnersAgain() throws Exception {
        String login = withSquad();
        rounds.add(Map.of("danger", "self_harm"));
        send(post("/api/squad/threads/group"), login, Map.of("text", "i wish i would not wake up")).andExpect(status().isOk());
        Squad s = settle(login);
        JsonNode chat = chat(login, "group");
        assertThat(chat.get("messages")).extracting(m -> m.get("who").asText()).containsExactly("user", "app");
        assertThat(chat.get("messages").get(1).get("payload").get("danger").asText()).isEqualTo("self_harm");
        assertThat(s.getPausedUntil()).isAfter(Instant.now());
        assertThat(squads.findReachable(Instant.now())).noneMatch(x -> x.getId().equals(s.getId()));
        send(post("/api/squad/threads/group"), login, Map.of("text", "ok, back to squats")).andExpect(status().isOk());
        settle(login);
        assertThat(sent.get(1).get("room").toString()).doesNotContain("wake up").contains("squats");
    }

    @Test
    void whenNobodyCanBeReachedTheMessageWaitsForARetry() throws Exception {
        String login = withSquad();
        rounds.add(new IllegalStateException("down"));
        send(post("/api/squad/threads/group"), login, Map.of("text", "anyone?")).andExpect(status().isOk());
        settle(login);
        Thread.sleep(4100);
        assertThat(chat(login, "group").get("stuck").asBoolean()).isTrue();
        rounds.add(round(false, beat("juno", "Me!")));
        send(post("/api/squad/threads/group/retry"), login, Map.of()).andExpect(status().isOk());
        settle(login);
        JsonNode chat = chat(login, "group");
        assertThat(chat.get("stuck").asBoolean()).isFalse();
        assertThat(chat.get("messages")).extracting(m -> m.get("who").asText()).containsExactly("user", "juno");
    }

    @Test
    void whatIsWrittenWhileTheyTalkIsAnsweredInTheSameConversation() throws Exception {
        String login = withSquad();
        CountDownLatch thinking = new CountDownLatch(1);
        CountDownLatch written = new CountDownLatch(1);
        when(ml.squadStep(any(), any(), anyString())).thenAnswer(call -> {
            sent.add(om.valueToTree(call.getArgument(1)));
            if (sent.size() == 1) {
                thinking.countDown();
                written.await();
            }
            return round(false, beat("juno", "answer " + sent.size()));
        });
        sent.clear(); // setting this up counts as a call
        send(post("/api/squad/threads/group"), login, Map.of("text", "one")).andExpect(status().isOk());
        thinking.await();
        assertThat(chat(login, "group").get("typing").asBoolean()).isTrue();
        send(post("/api/squad/threads/group"), login, Map.of("text", "two")).andExpect(status().isOk());
        written.countDown();
        settle(login);
        assertThat(sent).hasSize(2);
        assertThat(sent.get(1).get("room")).extracting(m -> m.get("say").asText()).containsExactly("one", "answer 1", "two");
        assertThat(messages.findBySquadIdAndSenderAndSeenFalseOrderByIdAsc(settle(login).getId(), "user")).isEmpty();
    }

    @Test
    void anOptionCanBeTappedOnceAndOnlyIfItWasOffered() throws Exception {
        String login = withSquad();
        Map<String, Object> bet = new HashMap<>(beat("juno", "Bet?"));
        bet.put("form", "bet");
        bet.put("options", List.of("Deal", "Not this time"));
        bet.put("bet", Map.of("on", "x", "forfeit", "y"));
        rounds.add(round(false, bet));
        send(post("/api/squad/threads/group"), login, Map.of("text", "hi")).andExpect(status().isOk());
        settle(login);
        long id = chat(login, "group").get("messages").get(1).get("id").asLong();
        send(post("/api/squad/threads/group"), login, Map.of("text", "Whatever", "reply", id)).andExpect(status().isConflict());
        send(post("/api/squad/threads/group"), login, Map.of("text", "Deal", "reply", id)).andExpect(status().isOk());
        settle(login);
        send(post("/api/squad/threads/group"), login, Map.of("text", "Deal", "reply", id)).andExpect(status().isConflict());
        assertThat(chat(login, "group").get("messages").get(1).get("payload").get("chosen").asText()).isEqualTo("Deal");
        JsonNode room = sent.get(sent.size() - 1).get("room");
        assertThat(room.get(room.size() - 1).get("form").asText()).isEqualTo("tap");
    }

    @Test
    void theOthersGoOnTalkingWhileAPictureIsMadeAndATapMeanwhileIsKept() throws Exception {
        String login = withSquad();
        CountDownLatch tapped = new CountDownLatch(1);
        when(ml.squadDraw(any(), any(), anyString())).thenAnswer(call -> {
            tapped.await();
            return Map.of("steps", List.of(Map.of("who", "juno", "do", "bow")));
        });
        Map<String, Object> ask = beat("juno", "Bet?", "stage", "bows");
        ask.put("options", List.of("Deal", "No"));
        rounds.add(round(true, ask));
        rounds.add(round(false, beat("kai", "Meanwhile.")));
        send(post("/api/squad/threads/group"), login, Map.of("text", "hi")).andExpect(status().isOk());
        settle(login);
        JsonNode bet = chat(login, "group").get("messages").get(1);
        assertThat(chat(login, "group").get("messages").get(2).get("text").asText()).isEqualTo("Meanwhile.");
        assertThat(bet.get("payload").get("drawing").asBoolean()).isTrue();
        send(post("/api/squad/threads/group"), login, Map.of("text", "Deal", "reply", bet.get("id").asLong())).andExpect(status().isOk());
        tapped.countDown();
        JsonNode payload = bet.get("payload");
        for (int i = 0; i < 100 && !payload.has("steps"); i++) {
            Thread.sleep(25);
            payload = chat(login, "group").get("messages").get(1).get("payload");
        }
        assertThat(payload.get("steps").get(0).get("do").asText()).isEqualTo("bow");
        assertThat(payload.get("chosen").asText()).isEqualTo("Deal");
    }

    @Test
    void messagesADayAreLimited() throws Exception {
        String login = withSquad();
        for (int i = 0; i < 5; i++) send(post("/api/squad/threads/group"), login, Map.of("text", "m" + i)).andExpect(status().isOk());
        send(post("/api/squad/threads/group"), login, Map.of("text", "one more")).andExpect(status().isTooManyRequests());
        send(post("/api/squad/threads/group"), login, Map.of("text", "x".repeat(301))).andExpect(status().isBadRequest());
    }

    @Test
    void settingsLeavingAndExport() throws Exception {
        String login = withSquad();
        String other = withSquad();
        send(post("/api/squad/threads/group"), login, Map.of("text", "remember me")).andExpect(status().isOk());
        settle(login);
        JsonNode v = read(send(put("/api/squad"), login, Map.of("muted", List.of("kai", "milo"), "proactive", false, "quietToday", true, "trainHour", -1)));
        assertThat(v.get("muted")).extracting(JsonNode::asText).containsExactly("kai");
        assertThat(v.get("proactive").asBoolean()).isFalse();
        assertThat(v.get("quietToday").asBoolean()).isTrue();
        assertThat(v.get("trainHour").isNull()).isTrue();
        assertThat(om.valueToTree(export.export(login)).get("SquadMessage").toString()).contains("remember me");
        assertThat(om.valueToTree(export.export(other)).toString()).doesNotContain("remember me");
        mockMvc.perform(delete("/api/squad/threads/group").with(as(login))).andExpect(status().isNoContent());
        assertThat(chat(login, "group").get("messages")).isEmpty();
        // who is in it is settled when it is formed
        send(put("/api/squad"), login, Map.of("partners", List.of("milo"))).andExpect(status().isConflict());
        mockMvc.perform(delete("/api/squad/everything").with(as(login))).andExpect(status().isNoContent());
        mockMvc.perform(get("/api/squad").with(as(login))).andExpect(status().isNoContent());
        assertThat(squads.findOneByUserLogin(other)).isPresent();
    }

    @Test
    void afterDisbandingTheGroupIsOnlyToBeReadThePrivateChatsGoOnAndTheNextSquadStartsFresh() throws Exception {
        String login = withSquad();
        Map<String, Object> knows = Map.of("partners", Map.of("juno", Map.of("diary", List.of("a")), "kai", Map.of("diary", List.of("b"))), "bet", Map.of("who", "juno"), "briefs", Map.of("kai", "x"));
        rounds.add(Map.of("beats", List.of(beat("juno", "In the group.")), "more", false, "memory", knows));
        send(post("/api/squad/threads/group"), login, Map.of("text", "hi all")).andExpect(status().isOk());
        settle(login);
        rounds.add(Map.of("beats", List.of(beat("kai", "Between us.")), "more", false, "memory", knows));
        send(post("/api/squad/threads/kai"), login, Map.of("text", "psst")).andExpect(status().isOk());
        settle(login);

        mockMvc.perform(delete("/api/squad").with(as(login))).andExpect(status().isNoContent());
        JsonNode over = read(mockMvc.perform(get("/api/squad").with(as(login))));
        assertThat(over.get("partners")).isEmpty();
        assertThat(over.get("threads")).isEmpty();
        assertThat(over.get("former")).extracting(t -> t.get("id").asText()).containsExactly("juno", "kai");
        assertThat(over.get("past").get(0).get("id").asText()).isEqualTo("group-1");
        assertThat(over.get("past").get(0).get("partners")).extracting(JsonNode::asText).containsExactly("juno", "kai");
        assertThat(read(mockMvc.perform(get("/api/squad/unread").with(as(login)))).get("squad").asBoolean()).isFalse();
        assertThat(chat(login, "group-1").get("messages").findValuesAsText("text")).containsExactly("hi all", "In the group.");
        send(post("/api/squad/threads/group-1"), login, Map.of("text", "anyone?")).andExpect(status().isConflict());
        send(post("/api/squad/threads/group"), login, Map.of("text", "anyone?")).andExpect(status().isNotFound());
        send(post("/api/squad/arrived"), login, Map.of()).andExpect(status().isNotFound());
        assertThat(squads.findReachable(Instant.now())).noneMatch(x -> x.getId().equals(settle(login).getId()));

        // Kai still answers, and knows it is over; a bet or a word from the coach went with the squad
        sent.clear();
        send(post("/api/squad/threads/kai"), login, Map.of("text", "still here?")).andExpect(status().isOk());
        settle(login);
        assertThat(sent.get(0).get("with").asText()).isEqualTo("kai");
        assertThat(sent.get(0).get("partners")).isEmpty();
        assertThat(sent.get(0).get("past").get(0).get("daysAgo").asInt()).isZero();
        assertThat(sent.get(0).get("memory").get("partners").has("juno")).isTrue();
        assertThat(sent.get(0).get("memory").has("bet") || sent.get(0).get("memory").has("briefs")).isFalse();
        assertThat(sent.get(0).get("room").toString()).contains("psst");

        // another squad, with Kai again: a new group, the same private chat
        settle(login);
        rounds.add(Map.of("beats", List.of(), "more", false, "memory", Map.of("partners", knows.get("partners"))));
        read(send(post("/api/squad"), login, Map.of("partners", List.of("kai", "milo"), "zone", "Asia/Shanghai")));
        settle(login);
        JsonNode next = read(mockMvc.perform(get("/api/squad").with(as(login))));
        assertThat(next.get("threads")).extracting(t -> t.get("id").asText()).containsExactly("group", "kai", "milo");
        assertThat(next.get("former")).extracting(t -> t.get("id").asText()).containsExactly("juno");
        assertThat(chat(login, "group").get("messages")).isEmpty();
        assertThat(chat(login, "kai").get("messages").findValuesAsText("text")).contains("Between us.");

        // deleting what is left of somebody makes them forget, too
        mockMvc.perform(delete("/api/squad/threads/juno").with(as(login))).andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/squad/threads/group-1").with(as(login))).andExpect(status().isNoContent());
        JsonNode clean = read(mockMvc.perform(get("/api/squad").with(as(login))));
        assertThat(clean.get("former")).isEmpty();
        assertThat(clean.get("past")).isEmpty();
        assertThat(settle(login).getMemory()).doesNotContain("juno");
    }

    @Test
    void whatWasBeingSaidWhenTheSquadIsDisbandedIsNotSaidInTheNextOne() throws Exception {
        String login = withSquad();
        CountDownLatch thinking = new CountDownLatch(1);
        CountDownLatch disbanded = new CountDownLatch(1);
        when(ml.squadStep(any(), any(), anyString())).thenAnswer(call -> {
            thinking.countDown();
            disbanded.await();
            return round(false, beat("juno", "Too late."));
        });
        thinkingAgain(login, thinking);
        mockMvc.perform(delete("/api/squad").with(as(login))).andExpect(status().isNoContent());
        read(send(post("/api/squad"), login, Map.of("partners", List.of("milo"), "zone", "Asia/Shanghai")));
        doAnswer(call -> round(false, beat("milo", "New here."))).when(ml).squadStep(any(), any(), anyString());
        disbanded.countDown();
        // the new squad waits for its turn to say hello
        for (int i = 0; i < 200 && chat(login, "group").get("messages").isEmpty(); i++) Thread.sleep(50);
        assertThat(chat(login, "group-1").get("messages").findValuesAsText("text")).containsExactly("hello?");
        assertThat(chat(login, "group").get("messages").findValuesAsText("text")).containsExactly("New here.");
    }

    private void thinkingAgain(String login, CountDownLatch thinking) throws Exception {
        send(post("/api/squad/threads/group"), login, Map.of("text", "hello?")).andExpect(status().isOk());
        thinking.await();
    }

    @Test
    void whatAPartnerKeepsIsJudgedWithATapAndAFistIsAnAnswerToo() throws Exception {
        String login = withSquad();
        Map<String, Object> page = beat("juno", "For you.");
        page.put("form", "keep");
        page.put("keep", "Most Honest Rest Day");
        page.put("options", List.of("I'll take it", "You keep it"));
        rounds.add(round(false, page));
        send(post("/api/squad/threads/group"), login, Map.of("text", "hi")).andExpect(status().isOk());
        settle(login);
        long id = chat(login, "group").get("messages").get(1).get("id").asLong();
        String fist = "/api/squad/threads/group/messages/" + id + "/fist";
        assertThat(read(mockMvc.perform(put(fist).with(as(login)))).get("payload").get("fist").asBoolean()).isTrue();
        assertThat(settle(login).getReactedAt()).isNotNull();
        long mine = chat(login, "group").get("messages").get(0).get("id").asLong();
        mockMvc.perform(put("/api/squad/threads/group/messages/" + mine + "/fist").with(as(login))).andExpect(status().isNotFound());
        send(post("/api/squad/threads/group"), login, Map.of("text", "I'll take it", "reply", id)).andExpect(status().isOk());
        settle(login);
        JsonNode kept = read(mockMvc.perform(get("/api/squad/kept/juno").with(as(login))));
        assertThat(kept).hasSize(1);
        assertThat(kept.get(0).get("text").asText()).isEqualTo("Most Honest Rest Day");
        assertThat(kept.get(0).get("chosen").asText()).isEqualTo("I'll take it");
        JsonNode seen = sent.get(sent.size() - 1).get("room").get(1);
        assertThat(seen.get("fist").asBoolean()).isTrue();
        assertThat(seen.get("keep").asText()).isEqualTo("Most Honest Rest Day");
        assertThat(read(mockMvc.perform(get("/api/squad").with(as(login)))).get("threads").get(1).get("kept").asInt()).isEqualTo(1);
        assertThat(read(mockMvc.perform(delete(fist).with(as(login)))).get("payload").has("fist")).isFalse();
    }

    @Test
    void olderMessagesComeAPageAtATime() throws Exception {
        String login = withSquad();
        Squad s = settle(login);
        for (int i = 0; i < 100; i++) {
            com.yxw1268.fyp.domain.SquadMessage m = new com.yxw1268.fyp.domain.SquadMessage();
            m.setSquad(s);
            m.setThread("kai");
            m.setSender("kai");
            m.setKind("act");
            m.setContent("m" + i);
            m.setCreatedAt(Instant.now());
            messages.saveAndFlush(m);
        }
        JsonNode latest = chat(login, "kai");
        assertThat(latest.get("messages")).hasSize(80);
        assertThat(latest.get("more").asBoolean()).isTrue();
        JsonNode older = read(mockMvc.perform(get("/api/squad/threads/kai?before=" + latest.get("messages").get(0).get("id").asLong()).with(as(login))));
        assertThat(older.get("messages")).extracting(m -> m.get("text").asText()).hasSize(20).startsWith("m0").endsWith("m19");
        assertThat(older.get("more").asBoolean()).isFalse();
    }

    @Test
    void trainingIsTalkedOverOnceADayWithWhatWasReallyLifted() throws Exception {
        String login = withSquad();
        assertThat(read(send(post("/api/squad/after"), login, Map.of())).get("talking").asBoolean()).isFalse();
        String today = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Shanghai")).toString();
        for (int i = 1; i <= 2; i++) {
            send(post("/api/training/sets"), login, Map.of("localDate", today, "exerciseId", "goblet_squat", "setIndex", i, "weightKg", 12, "reps", 10)).andExpect(status().isOk());
        }
        rounds.add(round(false, beat("juno", "And the prize goes to…")));
        assertThat(read(send(post("/api/squad/after"), login, Map.of())).get("talking").asBoolean()).isTrue();
        settle(login);
        assertThat(sent.get(0).get("kind").asText()).isEqualTo("after");
        assertThat(sent.get(0).get("logs").get(0).get("reps").toString()).isEqualTo("[10,10]");
        assertThat(sent.get(0).get("logs").get(0).get("weight").asText()).isEqualTo("12 kg");
        assertThat(read(send(post("/api/squad/after"), login, Map.of())).get("talking").asBoolean()).isFalse();
    }

    @Test
    void afterCheckingInThePartnersMayWriteInTheGroupOrInPrivateOrNotAtAll() throws Exception {
        String login = withSquad();
        messages.deleteAll(messages.findAll().stream().filter(m -> !m.isSeen()).toList());
        JsonNode before = read(mockMvc.perform(get("/api/squad/unread").with(as(login))));
        assertThat(before.get("squad").asBoolean()).isTrue();
        assertThat(before.get("arrivedAt").isNull()).isTrue();

        rounds.add(round(true, beat("kai", "About last time.", "where", "private")));
        rounds.add(round(false, beat("juno", "Doors open.", "where", "group")));
        assertThat(read(send(post("/api/squad/arrived"), login, Map.of())).get("arrivedAt").isNull()).isFalse();
        settle(login);
        assertThat(sent).hasSize(2).allMatch(b -> b.get("kind").asText().equals("arrived"));
        assertThat(sent.get(0).get("trainHour").asInt()).isEqualTo(19);
        // the other one knows that Kai had a turn, not what was said
        assertThat(sent.get(1).get("spoke").toString()).isEqualTo("[\"kai\"]");
        assertThat(sent.get(1).get("room").toString()).doesNotContain("About last time");
        assertThat(chat(login, "kai").get("messages").findValuesAsText("text")).containsExactly("About last time.");
        JsonNode badge = read(mockMvc.perform(get("/api/squad/unread").with(as(login))));
        assertThat(badge.get("note").get("thread").asText()).isEqualTo("group");
        assertThat(badge.get("note").get("message").get("text").asText()).isEqualTo("Doors open.");
        assertThat(chat(login, "group").get("messages").findValuesAsText("text")).contains("Doors open.").doesNotContain("About last time.");

        // once a day
        read(send(post("/api/squad/arrived"), login, Map.of()));
        settle(login);
        assertThat(sent).hasSize(2);
        assertThat(read(mockMvc.perform(get("/api/squad/unread").with(as(login)))).get("note").isNull()).isTrue();
    }

    @Test
    void nobodyIsAskedAfterCheckingInWhenTheUserWantsItQuietAndNothingIsSentOnceTrainingHasStarted() throws Exception {
        for (Map<String, Object> wish : List.<Map<String, Object>>of(Map.of("quietToday", true), Map.of("muted", List.of("juno", "kai")), Map.of("proactive", false))) {
            String login = withSquad();
            read(send(put("/api/squad"), login, wish));
            assertThat(read(send(post("/api/squad/arrived"), login, Map.of())).get("arrivedAt").isNull()).isFalse();
            settle(login);
            assertThat(sent).isEmpty();
        }
        String login = withSquad();
        String today = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Shanghai")).toString();
        send(post("/api/training/sets"), login, Map.of("localDate", today, "exerciseId", "goblet_squat", "setIndex", 1, "weightKg", 12, "reps", 10)).andExpect(status().isOk());
        rounds.add(round(false, beat("juno", "Too late.", "where", "group")));
        read(send(post("/api/squad/arrived"), login, Map.of()));
        settle(login);
        assertThat(chat(login, "group").get("messages").findValuesAsText("text")).doesNotContain("Too late.");
    }
}
