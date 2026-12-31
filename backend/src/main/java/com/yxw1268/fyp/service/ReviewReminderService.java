package com.yxw1268.fyp.service;

import com.yxw1268.fyp.domain.ReviewReminder;
import com.yxw1268.fyp.domain.User;
import com.yxw1268.fyp.repository.ReviewReminderRepository;
import com.yxw1268.fyp.repository.UserProfileRepository;
import com.yxw1268.fyp.repository.UserRepository;
import com.yxw1268.fyp.service.plan.Lang;
import java.security.SecureRandom;
import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * The Sunday email saying last week's review is ready, for users who asked for it. It says nothing about
 * their health or how the week went: mail passes through other companies and shows on lock screens.
 */
@Service
public class ReviewReminderService {

    private static final Logger LOG = LoggerFactory.getLogger(ReviewReminderService.class);

    /** Not earlier: the week's plan update runs at midnight UTC, which is 8 am in China and Singapore. */
    static final int FIRST_HOUR = 9;
    static final int LAST_HOUR = 21;
    /** A reminder that could not go out on time is still worth sending for this long. */
    static final int LATE_HOURS = 3;
    /** Keeps a busy hour under the mail service's rate limit. */
    private static final long PAUSE_MS = 300;

    /** @param email where it goes, shown next to the switch */
    public record View(boolean on, Integer hour, String zone, String email) {}

    private final ReviewReminderRepository reminders;
    private final UserRepository users;
    private final UserProfileRepository profiles;
    private final WeekReviewService reviews;
    private final ResendMailClient mail;
    private final String baseUrl;
    private final String apiUrl;
    private final SecureRandom random = new SecureRandom();

    public ReviewReminderService(
        ReviewReminderRepository reminders,
        UserRepository users,
        UserProfileRepository profiles,
        WeekReviewService reviews,
        ResendMailClient mail,
        @Value("${jhipster.mail.base-url:https://onyx-fit.app}") String baseUrl,
        @Value("${app.public-api-url:}") String apiUrl
    ) {
        this.reminders = reminders;
        this.users = users;
        this.profiles = profiles;
        this.reviews = reviews;
        this.mail = mail;
        this.baseUrl = baseUrl;
        this.apiUrl = apiUrl;
    }

    @Transactional(readOnly = true)
    public View get(String login) {
        return view(user(login), reminders.findOneByUserLogin(login));
    }

    @Transactional
    public View turnOn(String login, Integer hour, String zone, Instant now) {
        if (hour == null || hour < FIRST_HOUR || hour > LAST_HOUR) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The hour must be from " + FIRST_HOUR + " to " + LAST_HOUR + ".");
        }
        ZoneId zoneId = zone(zone).orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown time zone."));
        User user = user(login);
        ReviewReminder r = reminders.findOneByUserLogin(login).orElseGet(() -> {
            ReviewReminder fresh = new ReviewReminder();
            fresh.setUser(user);
            fresh.setOffToken(token());
            fresh.setCreatedAt(now);
            return fresh;
        });
        r.setHour(hour);
        r.setZone(zoneId.getId());
        ZonedDateTime local = now.atZone(zoneId);
        if (local.getDayOfWeek() == DayOfWeek.SUNDAY && local.getHour() >= hour) {
            r.setLastSunday(local.toLocalDate()); // the hour has gone by; they are in the app, not waiting for an email
        }
        return view(user, Optional.of(reminders.save(r)));
    }

    @Transactional
    public View turnOff(String login) {
        User user = user(login);
        reminders.deleteByUserId(user.getId());
        return view(user, Optional.empty());
    }

    /** From the email. Says nothing about whether the token was known. */
    public void turnOffByToken(String token) {
        reminders.deleteByOffToken(token);
    }

    /** On the same minutes as {@code SquadReach}: between them the database has nothing to do and can sleep. */
    @Scheduled(cron = "0 */30 * * * *")
    public void sendDue() {
        sendDue(Instant.now());
    }

    void sendDue(Instant now) {
        LocalDate utc = LocalDate.ofInstant(now, ZoneOffset.UTC);
        LocalDate sunday =
            switch (utc.getDayOfWeek()) {
                case SATURDAY -> utc.plusDays(1); // already Sunday in the far east
                case SUNDAY -> utc;
                case MONDAY -> utc.minusDays(1); // still Sunday in the west
                default -> null;
            };
        if (sunday == null) return;
        int sent = 0;
        int failed = 0;
        for (ReviewReminder r : reminders.findWaiting(sunday)) {
            if (!due(r, sunday, now) || reminders.claim(r.getId(), sunday) == 0) continue;
            try {
                if (!reviews.worthOpening(r.getUser().getLogin(), sunday)) continue;
                if (send(r, sunday)) {
                    sent++;
                } else {
                    failed++;
                    reminders.release(r.getId());
                }
                Thread.sleep(PAUSE_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (RuntimeException e) {
                failed++; // stays claimed: whatever is wrong with this one would be wrong again next time
                LOG.warn("Review reminder {} could not be prepared", r.getId(), e);
            }
        }
        if (sent + failed > 0) LOG.info("Review reminders: {} sent, {} failed", sent, failed);
    }

    private static boolean due(ReviewReminder r, LocalDate sunday, Instant now) {
        ZonedDateTime local = now.atZone(zone(r.getZone()).orElse(ZoneOffset.UTC));
        int late = local.getHour() - r.getHour();
        return local.toLocalDate().equals(sunday) && late >= 0 && late < LATE_HOURS;
    }

    private boolean send(ReviewReminder r, LocalDate sunday) {
        Lang lang = profiles.findOneByUserLogin(r.getUser().getLogin()).map(p -> Lang.of(p.getLocale())).orElse(Lang.EN);
        String off = baseUrl + "/reminder-off/" + r.getOffToken();
        String html =
            "<p>" +
            lang.pick("See whether the plan worked last week, and pick one thing for this week.", "看看上周的计划有没有起效，再选这周要抓的一件事。") +
            "</p><p><a href=\"" +
            baseUrl +
            "/review\">" +
            lang.pick("Open the review", "查看回顾") +
            "</a></p><p style=\"color:#757575;font-size:13px\">" +
            lang.pick("You turned on Sunday reminders in OnyxFit. ", "你在 OnyxFit 里开启了周日提醒。") +
            "<a href=\"" +
            off +
            "\" style=\"color:#757575\">" +
            lang.pick("Turn them off", "关闭提醒") +
            "</a></p>";
        // the mail app's own unsubscribe button (RFC 8058)
        Map<String, String> headers = apiUrl.isBlank()
            ? Map.of()
            : Map.of(
                "List-Unsubscribe",
                "<" + apiUrl + "/api/review/reminder/off?token=" + r.getOffToken() + ">",
                "List-Unsubscribe-Post",
                "List-Unsubscribe=One-Click"
            );
        // the same key on a retry: a first try that only seemed to fail is not sent twice
        return mail.send(
            r.getUser().getEmail(),
            lang.pick("Your weekly review is ready", "上周的回顾好了"),
            html,
            headers,
            "review-" + r.getId() + "-" + sunday
        );
    }

    private static View view(User user, Optional<ReviewReminder> r) {
        return new View(r.isPresent(), r.map(ReviewReminder::getHour).orElse(null), r.map(ReviewReminder::getZone).orElse(null), user.getEmail());
    }

    private User user(String login) {
        return users.findOneByLogin(login).orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
    }

    private static Optional<ZoneId> zone(String id) {
        if (id == null || id.length() > 64) return Optional.empty();
        try {
            return Optional.of(ZoneId.of(id));
        } catch (DateTimeException e) {
            return Optional.empty();
        }
    }

    private String token() {
        byte[] bytes = new byte[24];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
