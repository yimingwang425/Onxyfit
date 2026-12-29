package com.yxw1268.fyp.service.squad;

import com.yxw1268.fyp.domain.Squad;
import com.yxw1268.fyp.domain.SquadMessage;
import com.yxw1268.fyp.domain.User;
import com.yxw1268.fyp.domain.UserProfile;
import com.yxw1268.fyp.repository.SquadMessageRepository;
import com.yxw1268.fyp.repository.SquadRepository;
import com.yxw1268.fyp.repository.UserProfileRepository;
import com.yxw1268.fyp.repository.UserRepository;
import com.yxw1268.fyp.service.AiConsent;
import com.yxw1268.fyp.service.billing.BillingService;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

/**
 * The user's side of the training squad: who is in it, its chats, and how much it may write first.
 * Adults only, and only with consent to AI processing. The talking itself is {@link SquadTalk}.
 */
@Service
@Transactional
public class SquadService {

    public static final Set<String> PARTNERS = Set.of("milo", "rhea", "juno", "kai", "noa");
    static final String COACH = "coach";
    static final int MAX_PARTNERS = 2;
    static final int ADULT = 18;
    static final int MAX_TEXT = 300;
    /** No picture takes longer. */
    private static final Duration PICTURE = Duration.ofMinutes(3);
    private static final int PAGE = 80;
    private static final Duration RETENTION = Duration.ofDays(90);
    private static final Logger LOG = LoggerFactory.getLogger(SquadService.class);

    private final SquadRepository squads;
    private final SquadMessageRepository messages;
    private final UserRepository users;
    private final UserProfileRepository profiles;
    private final BillingService billing;
    private final SquadFacts facts;
    private final SquadTalk talk;
    private final int freePerDay;
    private final int proPerDay;

    public SquadService(
        SquadRepository squads,
        SquadMessageRepository messages,
        UserRepository users,
        UserProfileRepository profiles,
        BillingService billing,
        SquadFacts facts,
        SquadTalk talk,
        @Value("${app.squad.free-messages-per-day:20}") int freePerDay,
        @Value("${app.squad.pro-messages-per-day:200}") int proPerDay
    ) {
        this.squads = squads;
        this.messages = messages;
        this.users = users;
        this.profiles = profiles;
        this.billing = billing;
        this.facts = facts;
        this.talk = talk;
        this.freePerDay = freePerDay;
        this.proPerDay = proPerDay;
    }

    public record Message(Long id, String who, String kind, String text, Map<String, Object> payload, boolean read, Instant at) {}

    /** @param typing somebody is writing in it right now */
    public record ThreadView(String id, Message last, long unread, boolean typing) {}

    /** @param quietToday the user asked not to be written to today */
    public record View(
        List<String> partners,
        List<String> muted,
        Integer trainHour,
        boolean proactive,
        boolean quietToday,
        List<ThreadView> threads,
        long left,
        Instant createdAt,
        Instant arrivedAt
    ) {}

    /** @param stuck the squad did not manage to read the user's last message */
    public record Chat(List<Message> messages, boolean typing, boolean stuck, long left) {}

    /** @param trainHour 0 to 23, or -1 for "no fixed time" */
    public record Change(List<String> partners, List<String> muted, Integer trainHour, Boolean proactive, Boolean quietToday, String zone) {}

    // ------------------------------------------------------------------ the squad

    /** The user's squad, or null; being here counts as being back. */
    public View view(String login) {
        return squads
            .findOneByUserLogin(login)
            .map(s -> {
                s.setSeenAt(now());
                s.setAway(false);
                return viewOf(s, login);
            })
            .orElse(null);
    }

    /**
     * What the rest of the app shows of the squad.
     *
     * @param squad there is one
     * @param arrivedAt when the user checked in today, or null
     * @param note the newest message since then that the user has not seen, with the chat it is in
     */
    public record Badge(long unread, boolean squad, Instant arrivedAt, Note note) {}

    public record Note(String thread, Message message) {}

    @Transactional(readOnly = true)
    public Badge badge(String login) {
        Squad s = squads.findOneByUserLogin(login).orElse(null);
        if (s == null) return new Badge(0, false, null, null);
        Instant arrived = arrivedToday(s) ? s.getArrivedAt() : null;
        Note note = arrived == null
            ? null
            : messages
                .findFirstBySquadIdAndSenderNotInAndSeenFalseAndCreatedAtAfterOrderByIdDesc(s.getId(), List.of(SquadTalk.USER, SquadTalk.APP), arrived)
                .map(m -> new Note(m.getThread(), message(m)))
                .orElse(null);
        return new Badge(messages.unread(s.getId()), true, arrived, note);
    }

    /**
     * The user is at the gym. That is noted once a day, and the partners get the chance to write: who, where and whether
     * at all is up to them. Nobody is asked when the user wants it quiet or has started training.
     */
    public Badge arrived(String login) {
        Squad s = squad(login);
        if (arrivedToday(s)) return badge(login);
        s.setArrivedAt(now());
        s.setSeenAt(now());
        s.setAway(false);
        squads.saveAndFlush(s);
        UserProfile profile = profiles.findOneByUserLogin(login).orElse(null);
        boolean paused = s.getPausedUntil() != null && s.getPausedUntil().isAfter(now());
        boolean allMuted = SquadTalk.list(s.getMuted()).containsAll(SquadTalk.list(s.getPartners()));
        if (s.isProactive() && !paused && !allMuted && !today(s).equals(s.getQuietDate()) && AiConsent.of(profile).isPresent()) speak(s, login, SquadTalk.ARRIVED);
        return badge(login);
    }

    private static boolean arrivedToday(Squad s) {
        return s.getArrivedAt() != null && SquadFacts.local(s, s.getArrivedAt()).toLocalDate().equals(today(s));
    }

    public View create(String login, Change change) {
        allowed(login);
        if (squads.findOneByUserLogin(login).isPresent()) throw new ResponseStatusException(HttpStatus.CONFLICT, "There is a squad already.");
        User user = users.findOneByLogin(login).orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        Squad s = new Squad();
        s.setUser(user);
        s.setPartners(partners(change.partners()));
        s.setZone(zone(change.zone(), "UTC"));
        s.setTrainHour(hour(change.trainHour()));
        s.setProactive(!Boolean.FALSE.equals(change.proactive()));
        s.setCreatedAt(now());
        s.setSeenAt(now());
        squads.saveAndFlush(s);
        speak(s, login, "hello");
        return viewOf(s, login);
    }

    public View update(String login, Change change) {
        Squad s = squad(login);
        if (change.zone() != null) s.setZone(zone(change.zone(), s.getZone()));
        if (change.trainHour() != null) s.setTrainHour(hour(change.trainHour()));
        if (change.proactive() != null) s.setProactive(change.proactive());
        if (change.quietToday() != null) s.setQuietDate(change.quietToday() ? today(s) : null);
        if (change.muted() != null) {
            List<String> squad = members(s);
            s.setMuted(String.join(",", change.muted().stream().filter(squad::contains).distinct().toList()));
        }
        if (change.partners() != null) {
            String before = s.getPartners();
            s.setPartners(partners(change.partners()));
            // whoever is new makes an entrance; a one-to-one chat with somebody who left stays until deleted with the squad
            if (!SquadTalk.list(before).containsAll(SquadTalk.list(s.getPartners()))) {
                squads.saveAndFlush(s);
                speak(s, login, "hello");
            }
        }
        return viewOf(s, login);
    }

    /** Leaving takes one step, and takes everything that was said with it. */
    public void breakUp(String login) {
        users.findOneByLogin(login).ifPresent(u -> squads.deleteByUserId(u.getId()));
    }

    // ------------------------------------------------------------------ the chats

    public Chat read(String login, String thread) {
        Squad s = squad(login);
        checkThread(s, thread);
        messages.markSeen(s.getId(), thread);
        return chat(squad(login), login, thread);
    }

    /** @param reply the message whose option was tapped, or null for typed words */
    public Chat write(String login, String thread, String text, Long reply) {
        allowed(login);
        Squad s = squad(login);
        checkThread(s, thread);
        String content = text == null ? "" : text.strip();
        if (content.isEmpty() || content.length() > MAX_TEXT) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A message has 1 to " + MAX_TEXT + " characters.");
        }
        if (left(s, login) <= 0) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "limit");
        boolean tapped = false;
        if (reply != null) {
            tapped = talk.change(
                reply,
                m -> m.getThread().equals(thread) && m.getSquad().getId().equals(s.getId()),
                payload -> payload.get("options") instanceof List<?> options && options.contains(content) && payload.putIfAbsent("chosen", content) == null
            );
            if (!tapped) throw new ResponseStatusException(HttpStatus.CONFLICT, "That can no longer be chosen.");
        }
        messages.saveAndFlush(talk.fresh(s.getId(), thread, SquadTalk.USER, tapped ? "tap" : "type", content));
        s.setSeenAt(now());
        s.setAway(false);
        squads.saveAndFlush(s);
        speak(s, login, null);
        return chat(s, login, thread);
    }

    /** Tries again after the squad could not be reached. */
    public Chat retry(String login, String thread) {
        allowed(login);
        Squad s = squad(login);
        checkThread(s, thread);
        speak(s, login, null);
        return chat(s, login, thread);
    }

    public Chat clear(String login, String thread) {
        Squad s = squad(login);
        checkThread(s, thread);
        messages.clear(s.getId(), thread);
        return chat(squad(login), login, thread);
    }

    /** The user finished training and has the phone in hand: the squad talks it over, once a day. False when there is nothing to. */
    public boolean afterTraining(String login) {
        Squad s = squads.findOneByUserLogin(login).orElse(null);
        UserProfile profile = profiles.findOneByUserLogin(login).orElse(null);
        if (s == null || AiConsent.of(profile).isEmpty()) return false;
        LocalDate today = today(s);
        if (today.equals(s.getAfterDate())) return false;
        Map<String, Object> told = facts.of(s, profile, SquadFacts.local(s, now()));
        if (!(told.get("logs") instanceof List<?> logs) || logs.isEmpty()) return false;
        s.setAfterDate(today);
        s.setSeenAt(now());
        s.setAway(false);
        squads.saveAndFlush(s);
        speak(s, login, "after");
        return true;
    }

    @Scheduled(cron = "0 41 3 * * *")
    public void deleteOldMessages() {
        LOG.info("Squad retention: deleted {} messages", messages.deleteOlderThan(Instant.now().minus(RETENTION)));
    }

    // ------------------------------------------------------------------ helpers

    private void allowed(String login) {
        UserProfile profile = profiles
            .findOneByUserLogin(login)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Set up your profile first."));
        if (profile.getAge() == null || profile.getAge() < ADULT) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "adults");
        AiConsent.require(profile);
    }

    private Squad squad(String login) {
        return squads.findOneByUserLogin(login).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private static List<String> members(Squad s) {
        List<String> all = new ArrayList<>(SquadTalk.list(s.getPartners()));
        all.add(COACH);
        return all;
    }

    private static void checkThread(Squad s, String thread) {
        if (!SquadTalk.GROUP.equals(thread) && !SquadTalk.list(s.getPartners()).contains(thread)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    private static String partners(List<String> asked) {
        Set<String> chosen = new LinkedHashSet<>(asked == null ? List.of() : asked);
        if (chosen.isEmpty() || chosen.size() > MAX_PARTNERS || !PARTNERS.containsAll(chosen)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose one or two partners.");
        }
        return String.join(",", chosen);
    }

    private static Integer hour(Integer hour) {
        if (hour == null || hour < 0) return null;
        if (hour > 23) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The hour must be from 0 to 23.");
        return hour;
    }

    private static String zone(String zone, String otherwise) {
        try {
            return zone == null ? otherwise : ZoneId.of(zone).getId();
        } catch (RuntimeException e) {
            return otherwise;
        }
    }

    private static LocalDate today(Squad s) {
        return SquadFacts.local(s, Instant.now()).toLocalDate();
    }

    private long left(Squad s, String login) {
        Instant midnight = today(s).atStartOfDay(SquadFacts.local(s, Instant.now()).getZone()).toInstant();
        long used = messages.countBySquadIdAndSenderAndCreatedAtAfter(s.getId(), SquadTalk.USER, midnight);
        return Math.max(0, (billing.isPro(login) ? proPerDay : freePerDay) - used);
    }

    private View viewOf(Squad s, String login) {
        List<String> threads = new ArrayList<>(List.of(SquadTalk.GROUP));
        threads.addAll(SquadTalk.list(s.getPartners()));
        return new View(
            SquadTalk.list(s.getPartners()),
            SquadTalk.list(s.getMuted()),
            s.getTrainHour(),
            s.isProactive(),
            today(s).equals(s.getQuietDate()),
            threads
                .stream()
                .map(t ->
                    new ThreadView(
                        t,
                        messages.findBySquadIdAndThreadOrderByIdDesc(s.getId(), t, PageRequest.of(0, 1)).stream().findFirst().map(this::message).orElse(null),
                        messages.unread(s.getId(), t),
                        typing(s, t)
                    )
                )
                .toList(),
            left(s, login),
            s.getCreatedAt(),
            arrivedToday(s) ? s.getArrivedAt() : null
        );
    }

    private Chat chat(Squad s, String login, String thread) {
        List<SquadMessage> recent = new ArrayList<>(messages.findBySquadIdAndThreadOrderByIdDesc(s.getId(), thread, PageRequest.of(0, PAGE)));
        Collections.reverse(recent);
        boolean busy = s.getBusyUntil() != null && s.getBusyUntil().isAfter(Instant.now());
        // a moment's grace: the squad may be about to pick it up
        boolean stuck = !busy && recent.stream().anyMatch(m -> SquadTalk.USER.equals(m.getSender()) && !m.isSeen() && m.getCreatedAt().isBefore(Instant.now().minusSeconds(4)));
        return new Chat(recent.stream().map(this::message).toList(), typing(s, thread), stuck, left(s, login));
    }

    private static boolean typing(Squad s, String thread) {
        return thread.equals(s.getBusyThread()) && s.getBusyUntil() != null && s.getBusyUntil().isAfter(Instant.now());
    }

    private Message message(SquadMessage m) {
        Map<String, Object> payload = talk.parse(m.getPayload());
        // a restart in the middle of a picture leaves the mark behind
        if (m.getCreatedAt().isBefore(Instant.now().minus(PICTURE))) payload.remove(SquadTalk.DRAWING);
        return new Message(m.getId(), m.getSender(), m.getKind(), m.getContent(), payload, m.isSeen(), m.getCreatedAt());
    }

    /** Starts once what was written is committed, so that the talking finds it. */
    private void speak(Squad s, String login, String kind) {
        Long id = s.getId();
        TransactionSynchronizationManager.registerSynchronization(
            new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    talk.start(id, login, kind, false);
                }
            }
        );
    }

    private static Instant now() {
        return Instant.now().truncatedTo(ChronoUnit.MILLIS);
    }
}
