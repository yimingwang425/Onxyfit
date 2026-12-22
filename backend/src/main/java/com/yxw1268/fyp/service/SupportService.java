package com.yxw1268.fyp.service;

import com.yxw1268.fyp.domain.SupportMessage;
import com.yxw1268.fyp.domain.SupportThread;
import com.yxw1268.fyp.domain.User;
import com.yxw1268.fyp.repository.SubscriptionRepository;
import com.yxw1268.fyp.repository.SupportMessageRepository;
import com.yxw1268.fyp.repository.SupportThreadRepository;
import com.yxw1268.fyp.repository.UserProfileRepository;
import com.yxw1268.fyp.repository.UserRepository;
import com.yxw1268.fyp.service.plan.Lang;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

/**
 * Customer support: the user's side of the conversation, and the inbox it lands in. Answered by people;
 * nothing here goes to the AI. Both sides poll while a conversation is open, and whoever is away gets one
 * email for however many messages wait for them.
 */
@Service
@Transactional
public class SupportService {

    private static final Logger LOG = LoggerFactory.getLogger(SupportService.class);

    static final int MAX_LENGTH = 1000;
    static final int MESSAGES_PER_DAY = 50;
    private static final int SHOWN = 200;
    private static final int INBOX = 100;
    /** Someone who polled this recently is looking at the conversation. */
    private static final Duration ONLINE = Duration.ofSeconds(45);
    private static final Duration RETENTION = Duration.ofDays(365);

    private final SupportThreadRepository threads;
    private final SupportMessageRepository messages;
    private final UserRepository users;
    private final UserProfileRepository profiles;
    private final SubscriptionRepository subscriptions;
    private final SupportMailer mailer;
    private final DailyCounter counter = new DailyCounter();

    public SupportService(
        SupportThreadRepository threads,
        SupportMessageRepository messages,
        UserRepository users,
        UserProfileRepository profiles,
        SubscriptionRepository subscriptions,
        SupportMailer mailer
    ) {
        this.threads = threads;
        this.messages = messages;
        this.users = users;
        this.profiles = profiles;
        this.subscriptions = subscriptions;
        this.mailer = mailer;
    }

    public record Message(Long id, boolean staff, String text, Instant at) {}

    /** The user's own view. */
    public record Conversation(List<Message> messages, boolean closed) {}

    /** A line of the inbox. */
    public record InboxItem(
        Long id,
        String login,
        String preview,
        Instant lastMessageAt,
        int unread,
        boolean waiting,
        boolean closed,
        boolean online
    ) {}

    /** What support sees of the user: enough to help with the app, nothing about their body or health. */
    public record Detail(InboxItem thread, List<Message> messages, String client, Instant joinedAt, String subscription, boolean hasProfile) {}

    // ------------------------------------------------------------------ the user

    /** The conversation, which this marks as read. */
    public Conversation read(String login) {
        return threads
            .findOneByUserLogin(login)
            .map(t -> {
                t.setUserUnread(0);
                t.setUserSeenAt(now());
                return new Conversation(messagesOf(t), t.isClosed());
            })
            .orElseGet(() -> new Conversation(List.of(), false));
    }

    @Transactional(readOnly = true)
    public int unread(String login) {
        return threads.findOneByUserLogin(login).map(SupportThread::getUserUnread).orElse(0);
    }

    public Conversation write(String login, String text, String client) {
        String content = checked(text);
        if (!counter.allows(login, "support", MESSAGES_PER_DAY)) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "That's the limit of messages for today.");
        }
        SupportThread t = threads.findOneByUserLogin(login).orElseGet(() -> open(login));
        t.setClosed(false);
        t.setClient(shorten(client == null ? "" : client.replaceAll("[^\\p{L}\\p{N} .·_-]", ""), 80));
        t.setUserSeenAt(now());
        t.setUserUnread(0);
        boolean first = t.getStaffUnread() == 0;
        t.setStaffUnread(t.getStaffUnread() + 1);
        add(t, false, content);
        if (first) afterCommit(mailer::userWrote);
        return new Conversation(messagesOf(t), false);
    }

    // ------------------------------------------------------------------ support

    @Transactional(readOnly = true)
    public List<InboxItem> inbox(boolean closed) {
        return threads.inbox(closed, PageRequest.of(0, INBOX)).stream().map(SupportService::item).toList();
    }

    @Transactional(readOnly = true)
    public long waiting() {
        return threads.countByClosedFalseAndLastFromStaffFalse();
    }

    /** One conversation, which this marks as read by support. */
    public Detail open(Long id) {
        SupportThread t = thread(id);
        t.setStaffUnread(0);
        return detail(t);
    }

    public Detail reply(Long id, String text) {
        String content = checked(text);
        SupportThread t = thread(id);
        boolean notify = t.getUserUnread() == 0 && !online(t);
        t.setClosed(false);
        t.setStaffUnread(0);
        t.setUserUnread(t.getUserUnread() + 1);
        add(t, true, content);
        String email = t.getUser().getEmail();
        if (notify && email != null) {
            Lang lang = profiles.findOneByUserLogin(t.getUser().getLogin()).map(p -> Lang.of(p.getLocale())).orElse(Lang.EN);
            afterCommit(() -> mailer.staffReplied(email, lang));
        }
        return detail(t);
    }

    public Detail setClosed(Long id, boolean closed) {
        SupportThread t = thread(id);
        t.setClosed(closed);
        return detail(t);
    }

    @Scheduled(cron = "0 27 3 * * *")
    public void deleteOldData() {
        LOG.info("Support retention: deleted {} conversations", threads.deleteOlderThan(Instant.now().minus(RETENTION)));
    }

    // ------------------------------------------------------------------ helpers

    private SupportThread open(String login) {
        User user = users.findOneByLogin(login).orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        SupportThread t = new SupportThread();
        t.setUser(user);
        t.setLastMessageAt(now());
        return threads.save(t);
    }

    private SupportThread thread(Long id) {
        return threads.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private void add(SupportThread t, boolean staff, String content) {
        SupportMessage m = new SupportMessage();
        m.setThread(t);
        m.setFromStaff(staff);
        m.setContent(content);
        m.setCreatedAt(now());
        messages.saveAndFlush(m);
        t.setLastFromStaff(staff);
        t.setLastMessageAt(m.getCreatedAt());
        t.setPreview(shorten(content.replaceAll("\\s+", " "), 120));
    }

    private List<Message> messagesOf(SupportThread t) {
        List<Message> out = new ArrayList<>(
            messages
                .findByThreadIdOrderByIdDesc(t.getId(), PageRequest.of(0, SHOWN))
                .stream()
                .map(m -> new Message(m.getId(), m.isFromStaff(), m.getContent(), m.getCreatedAt()))
                .toList()
        );
        Collections.reverse(out);
        return out;
    }

    private Detail detail(SupportThread t) {
        String login = t.getUser().getLogin();
        return new Detail(
            item(t),
            messagesOf(t),
            t.getClient(),
            t.getUser().getCreatedDate(),
            subscriptions.findOneByUserLogin(login).map(s -> s.getStatus()).orElse(null),
            profiles.findOneByUserLogin(login).isPresent()
        );
    }

    private static InboxItem item(SupportThread t) {
        return new InboxItem(
            t.getId(),
            t.getUser().getLogin(),
            t.getPreview(),
            t.getLastMessageAt(),
            t.getStaffUnread(),
            !t.isClosed() && !t.isLastFromStaff(),
            t.isClosed(),
            online(t)
        );
    }

    private static boolean online(SupportThread t) {
        return t.getUserSeenAt() != null && t.getUserSeenAt().isAfter(Instant.now().minus(ONLINE));
    }

    private static String checked(String text) {
        String content = text == null ? "" : text.strip();
        if (content.isEmpty() || content.length() > MAX_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A message has 1 to " + MAX_LENGTH + " characters.");
        }
        return content;
    }

    /** Cut without splitting an emoji in two. */
    private static String shorten(String s, int max) {
        if (s.length() <= max) return s;
        return s.substring(0, Character.isHighSurrogate(s.charAt(max - 1)) ? max - 1 : max);
    }

    private static Instant now() {
        return Instant.now().truncatedTo(ChronoUnit.MILLIS);
    }

    private static void afterCommit(Runnable action) {
        TransactionSynchronizationManager.registerSynchronization(
            new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            }
        );
    }
}
