package com.yxw1268.fyp.service.squad;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yxw1268.fyp.domain.Squad;
import com.yxw1268.fyp.domain.SquadMessage;
import com.yxw1268.fyp.domain.UserProfile;
import com.yxw1268.fyp.repository.SquadMessageRepository;
import com.yxw1268.fyp.repository.SquadRepository;
import com.yxw1268.fyp.repository.UserProfileRepository;
import com.yxw1268.fyp.service.AiConsent;
import com.yxw1268.fyp.service.MlServiceClient;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The squad talking: asks the agents for one round at a time and puts each message in the chat as it comes,
 * so the app can show them one after another. One conversation at a time per squad; what the user writes
 * meanwhile is picked up before the turn is given back. Runs outside the request that started it.
 */
@Component
public class SquadTalk {

    public static final String GROUP = "group";
    public static final String USER = "user";
    public static final String APP = "app";
    /** What a user wrote that the partners must never see again: the safety card answered it. */
    public static final String HELD = "held";
    public static final String DANGER = "danger";
    /** Something a partner adds to the thing of theirs that grows, for the user to pass or send back. */
    static final String KEEP = "keep";
    static final String HELLO = "hello";
    private static final Duration HELLO_WAIT = Duration.ofSeconds(2);
    private static final int HELLO_TRIES = 60;
    /** The user checked in at the gym: each partner may write once, in the group or in private, or not. */
    static final String ARRIVED = "arrived";
    /** Not a chat: nobody is shown as typing while they make up their minds. */
    private static final String NOWHERE = "-";
    /** The picture is still being made. */
    static final String DRAWING = "drawing";

    private static final Logger LOG = LoggerFactory.getLogger(SquadTalk.class);
    private static final Duration TURN = Duration.ofMinutes(3);
    /** Nobody writes first for this long after a message that got the safety card. */
    static final Duration PAUSE_AFTER_DANGER = Duration.ofDays(7);
    private static final int MAX_ROUNDS = 6;
    private static final int MAX_EXCHANGES = 5;
    private static final int ROOM = 30;

    private final SquadRepository squads;
    private final SquadMessageRepository messages;
    private final UserProfileRepository profiles;
    private final SquadFacts facts;
    private final MlServiceClient ml;
    private final ObjectMapper json;
    private final TransactionTemplate transaction;
    private final Executor talking;
    private final Executor drawing;

    public SquadTalk(
        SquadRepository squads,
        SquadMessageRepository messages,
        UserProfileRepository profiles,
        SquadFacts facts,
        MlServiceClient ml,
        ObjectMapper json,
        TransactionTemplate transaction,
        @Qualifier(SquadExecutor.TALKING) Executor talking,
        @Qualifier(SquadExecutor.DRAWING) Executor drawing
    ) {
        this.squads = squads;
        this.messages = messages;
        this.profiles = profiles;
        this.facts = facts;
        this.ml = ml;
        this.json = json;
        this.transaction = transaction;
        this.talking = talking;
        this.drawing = drawing;
    }

    /**
     * @param kind hello, soon, arrived, after, rest, missed or away; null to only answer what the user wrote
     * @param proactive nobody asked for it: it counts against how often the squad may write first
     */
    public void start(Long squadId, String login, String kind, boolean proactive) {
        talking.execute(() -> talk(squadId, login, kind, proactive, 0));
    }

    /** @param waited how often a new squad has already waited for its turn to say hello */
    private void talk(Long squadId, String login, String occasion, boolean proactive, int waited) {
        String thread = ARRIVED.equals(occasion) ? NOWHERE : GROUP;
        for (int i = 0; i < MAX_EXCHANGES; i++) {
            if (squads.claim(squadId, thread, Instant.now(), Instant.now().plus(TURN)) == 0) {
                // whoever is talking will see what the user wrote; but it may be the squad before this one, just disbanded
                if (i == 0 && HELLO.equals(occasion) && waited < HELLO_TRIES) {
                    CompletableFuture.delayedExecutor(HELLO_WAIT.toMillis(), TimeUnit.MILLISECONDS, talking).execute(() ->
                        talk(squadId, login, occasion, proactive, waited + 1)
                    );
                }
                return;
            }
            boolean spoke;
            try {
                if (i == 0 && occasion != null) speak(squadId, login, GROUP, occasion, proactive, List.of());
                spoke = answer(squadId, login);
            } catch (RuntimeException e) {
                LOG.warn("Squad {} could not talk: {}", squadId, e.getMessage());
                return;
            } finally {
                squads.release(squadId);
            }
            // something written between the last look and giving the turn back would otherwise wait for ever
            if (!spoke || unanswered(squadId).isEmpty()) return;
        }
    }

    private List<SquadMessage> unanswered(Long squadId) {
        return messages.findBySquadIdAndSenderAndSeenFalseOrderByIdAsc(squadId, USER);
    }

    /** Answers everything the user wrote; false when the agents could not be reached. */
    private boolean answer(Long squadId, String login) {
        for (int i = 0; i < MAX_EXCHANGES; i++) {
            List<SquadMessage> waiting = unanswered(squadId);
            if (waiting.isEmpty()) return true;
            String thread = waiting.get(0).getThread();
            List<SquadMessage> here = waiting.stream().filter(m -> m.getThread().equals(thread)).toList();
            if (!speak(squadId, login, thread, GROUP.equals(thread) ? "chat" : "direct", false, here)) return false;
        }
        return true;
    }

    private boolean speak(Long squadId, String login, String thread, String kind, boolean proactive, List<SquadMessage> asked) {
        UserProfile profile = profiles.findOneByUserLogin(login).orElse(null);
        Optional<AiConsent> consent = AiConsent.of(profile);
        Squad squad = squads.findById(squadId).orElse(null);
        if (squad == null || consent.isEmpty()) return false;
        Map<String, Object> body = new LinkedHashMap<>(facts.of(squad, profile, SquadFacts.local(squad, Instant.now())));
        body.put("kind", kind);
        body.put("partners", list(squad.getPartners()));
        body.put("past", pastFacts(squad));
        boolean arrived = ARRIVED.equals(kind);
        body.put("muted", proactive || arrived ? list(squad.getMuted()) : List.of());
        List<String> spoke = new ArrayList<>();
        if (arrived) {
            body.put("trainHour", squad.getTrainHour());
            body.put("spoke", spoke);
        }
        if ("direct".equals(kind)) body.put("with", thread);
        List<Map<String, Object>> room = room(squadId, thread, asked);
        int since = asked.size();
        asked.forEach(m -> room.add(line(m)));
        String memory = squad.getMemory();
        String trace = UUID.randomUUID().toString();
        List<SquadMessage> unread = new ArrayList<>(asked);
        boolean more = true;
        for (int round = 0; round < MAX_ROUNDS && more; round++) {
            squads.keepTurn(squadId, arrived ? NOWHERE : thread, Instant.now().plus(TURN));
            body.put("room", room);
            body.put("since", since);
            body.put("memory", parse(memory));
            Map<String, Object> said = ml.squadStep(consent.orElseThrow(), body, trace);
            if (said.get("danger") instanceof String danger) {
                hold(squadId, thread, unread, danger);
                return true;
            }
            if (!(said.get("beats") instanceof List<?> beats)) return round > 0;
            // the set has begun while they were thinking: from now on nobody writes
            if (arrived && training(squad, profile)) return true;
            if (!still(squad)) return true; // disbanded while they were thinking
            // read by the squad: from here the user sees that it arrived
            unread.forEach(m -> m.setSeen(true));
            messages.saveAll(unread);
            unread.clear();
            memory = write(said.get("memory"));
            squads.remember(squadId, memory);
            for (Object raw : beats) {
                if (!(raw instanceof Map<?, ?> beat)) continue;
                boolean apart = arrived && "private".equals(beat.get("where")) && beat.get("who") != null;
                SquadMessage m = save(squad, apart ? String.valueOf(beat.get("who")) : thread, beat, proactive);
                if (m == null) return true;
                spoke.add(m.getSender());
                if (!apart) {
                    room.add(line(m));
                    since++;
                }
                if (beat.get("stage") != null && beat.get("steps") == null) {
                    Map<String, Object> request = Map.of("partners", body.get("partners"), "memory", parse(memory), "room", List.copyOf(room), "beat", beat);
                    drawing.execute(() -> draw(consent.orElseThrow(), request, m.getId(), trace));
                }
            }
            more = Boolean.TRUE.equals(said.get("more"));
            // the user went on writing: that is part of this conversation
            List<SquadMessage> added = asked.isEmpty() ? List.of() : unanswered(squadId).stream().filter(m -> m.getThread().equals(thread)).toList();
            if (!added.isEmpty()) {
                unread.addAll(added);
                added.forEach(m -> room.add(line(m)));
                since += added.size();
                more = true;
            }
        }
        return true;
    }

    private boolean training(Squad squad, UserProfile profile) {
        return facts.of(squad, profile, SquadFacts.local(squad, Instant.now())).get("logs") instanceof List<?> logs && !logs.isEmpty();
    }

    /**
     * The words are already on the phone; this adds the picture while the others go on talking. The picture is kept
     * with its message, and what the partners remember of their own moves is read from there.
     */
    private void draw(AiConsent consent, Map<String, Object> request, Long messageId, String trace) {
        List<?> steps = List.of();
        try {
            if (ml.squadDraw(consent, request, trace).get("steps") instanceof List<?> drawn) steps = drawn;
        } catch (RuntimeException e) {
            LOG.info("Squad picture left out: {}", e.getMessage());
        }
        List<?> found = steps;
        change(messageId, m -> true, payload -> {
            payload.remove(DRAWING);
            if (!found.isEmpty()) payload.put("steps", found);
            return true;
        });
    }

    /** Changes what goes with a message, one at a time: the user may tap an option while its picture arrives. False when it is not there or was left alone. */
    boolean change(Long messageId, Predicate<SquadMessage> which, Predicate<Map<String, Object>> change) {
        return Boolean.TRUE.equals(
            transaction.execute(status -> {
                SquadMessage m = messages.findForUpdateById(messageId).orElse(null);
                if (m == null || !which.test(m)) return false;
                Map<String, Object> payload = parse(m.getPayload());
                if (!change.test(payload)) return false;
                m.setPayload(write(payload));
                return true;
            })
        );
    }

    /** Fixed words answer, chosen by the app from the kind: no character, and nothing a model wrote. */
    private void hold(Long squadId, String thread, List<SquadMessage> written, String danger) {
        written.forEach(m -> {
            m.setKind(HELD);
            m.setSeen(true);
        });
        messages.saveAll(written);
        SquadMessage card = fresh(squadId, thread, APP, DANGER, "");
        card.setPayload(write(Map.of("danger", danger)));
        messages.save(card);
        squads.pause(squadId, Instant.now().plus(PAUSE_AFTER_DANGER));
        LOG.info("Squad {} showed the safety card", squadId); // which kind stays out of the log
    }

    /** Whether this is the squad that was talking: it may have been disbanded, and even another one formed. */
    private static boolean same(Squad was, Squad now) {
        return was.getPartners().equals(now.getPartners()) && was.getCreatedAt().equals(now.getCreatedAt());
    }

    private boolean still(Squad was) {
        return squads.findById(was.getId()).filter(now -> same(was, now)).isPresent();
    }

    /** Null when the squad was disbanded meanwhile: its group is closed, and the next one is not told what it had to say. */
    private SquadMessage save(Squad squad, String thread, Map<?, ?> beat, boolean proactive) {
        SquadMessage m = fresh(squad.getId(), thread, String.valueOf(beat.get("who")), String.valueOf(beat.get("form")), text(beat.get("say"), 600));
        m.setProactive(proactive);
        Map<String, Object> payload = new LinkedHashMap<>();
        for (String key : List.of("stage", "prop", "steps", "options", "board", "bet", KEEP)) {
            if (beat.get(key) != null) payload.put(key, beat.get(key));
        }
        if (beat.get("stage") != null && beat.get("steps") == null) payload.put(DRAWING, true);
        m.setPayload(payload.isEmpty() ? null : write(payload));
        return transaction.execute(status -> squads.findForUpdateById(squad.getId()).filter(now -> same(squad, now)).map(now -> messages.save(m)).orElse(null));
    }

    SquadMessage fresh(Long squadId, String thread, String sender, String kind, String content) {
        SquadMessage m = new SquadMessage();
        m.setSquad(squads.getReferenceById(squadId));
        m.setThread(thread);
        m.setSender(sender);
        m.setKind(kind);
        m.setContent(content);
        m.setCreatedAt(Instant.now());
        return m;
    }

    /** What was said before, without what the safety card answered and without what is about to be asked. */
    private List<Map<String, Object>> room(Long squadId, String thread, List<SquadMessage> asked) {
        List<SquadMessage> recent = new ArrayList<>(messages.findBySquadIdAndThreadOrderByIdDesc(squadId, thread, PageRequest.of(0, ROOM)));
        Collections.reverse(recent);
        List<Long> skip = asked.stream().map(SquadMessage::getId).toList();
        return new ArrayList<>(
            recent.stream().filter(m -> !skip.contains(m.getId()) && !APP.equals(m.getSender()) && !HELD.equals(m.getKind())).map(this::line).toList()
        );
    }

    private Map<String, Object> line(SquadMessage m) {
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("who", m.getSender());
        b.put("form", m.getKind());
        b.put("say", m.getContent());
        Map<String, Object> payload = parse(m.getPayload());
        for (String key : List.of("stage", "prop", "options", "steps", KEEP, "fist")) {
            if (payload.get(key) != null) b.put(key, payload.get(key));
        }
        return b;
    }

    /** The squads before this one, for those who were in them. */
    private List<Map<String, Object>> pastFacts(Squad squad) {
        LocalDate today = SquadFacts.local(squad, Instant.now()).toLocalDate();
        return readPast(squad.getPast())
            .stream()
            .map(p -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("partners", p.partners());
                m.put("sessions", p.sessions());
                m.put("daysAgo", SquadFacts.local(squad, p.to()).toLocalDate().until(today, ChronoUnit.DAYS));
                return m;
            })
            .toList();
    }

    List<SquadService.Past> readPast(String s) {
        try {
            return s == null ? List.of() : json.readValue(s, new TypeReference<List<SquadService.Past>>() {});
        } catch (JsonProcessingException e) {
            LOG.warn("Unreadable past of a squad: {}", e.getOriginalMessage());
            return List.of();
        }
    }

    static List<String> list(String csv) {
        return csv == null || csv.isBlank() ? List.of() : Arrays.asList(csv.split(","));
    }

    private static String text(Object value, int max) {
        String s = value == null ? "" : String.valueOf(value);
        return s.length() <= max ? s : s.substring(0, max);
    }

    @SuppressWarnings("unchecked")
    Map<String, Object> parse(String s) {
        try {
            return s == null ? new LinkedHashMap<>() : json.readValue(s, LinkedHashMap.class);
        } catch (JsonProcessingException e) {
            return new LinkedHashMap<>();
        }
    }

    String write(Object value) {
        try {
            return json.writeValueAsString(value == null ? Map.of() : value);
        } catch (JsonProcessingException e) {
            return "{}";
        }
    }
}
