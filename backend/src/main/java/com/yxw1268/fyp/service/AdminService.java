package com.yxw1268.fyp.service;

import com.yxw1268.fyp.domain.Subscription;
import com.yxw1268.fyp.domain.User;
import com.yxw1268.fyp.repository.AuthorityRepository;
import com.yxw1268.fyp.repository.UserRepository;
import com.yxw1268.fyp.security.AuthoritiesConstants;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Who the administrators are, and the numbers on the admin console. */
@Service
@Transactional
public class AdminService {

    private static final Logger LOG = LoggerFactory.getLogger(AdminService.class);

    private final UserRepository users;
    private final AuthorityRepository authorities;
    private final SupportService support;
    private final EntityManager em;
    private final List<String> adminLogins;

    public AdminService(
        UserRepository users,
        AuthorityRepository authorities,
        SupportService support,
        EntityManager em,
        @Value("${app.admin.logins:}") List<String> adminLogins
    ) {
        this.users = users;
        this.authorities = authorities;
        this.support = support;
        this.em = em;
        this.adminLogins = adminLogins;
    }

    /**
     * Makes the accounts named in ADMIN_LOGINS administrators. Goes by login, never by email: a login is an
     * address its owner proved with a code, while the email field can be edited freely.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void grantAdmins() {
        grantAdmins(adminLogins);
    }

    void grantAdmins(List<String> logins) {
        for (String login : logins) {
            if (login.isBlank()) continue;
            User user = users.findOneWithAuthoritiesByLogin(login.strip().toLowerCase()).filter(User::isActivated).orElse(null);
            if (user == null) {
                LOG.warn("ADMIN_LOGINS names an account that does not exist yet: register it, then restart");
            } else if (user.getAuthorities().stream().noneMatch(a -> AuthoritiesConstants.ADMIN.equals(a.getName()))) {
                authorities.findById(AuthoritiesConstants.ADMIN).ifPresent(user.getAuthorities()::add);
                users.save(user);
                LOG.info("User {} is now an administrator", user.getId());
            }
        }
    }

    /** @param active accounts that logged food, trained, checked in or talked to the coach in the last 7 days */
    public record Overview(long users, long newUsers, long withPlan, long active, long trials, long paid, long waiting) {}

    @Transactional(readOnly = true)
    public Overview overview() {
        Instant week = Instant.now().minus(7, ChronoUnit.DAYS);
        return new Overview(
            count("select count(u) from User u where u.activated = true", null),
            count("select count(u) from User u where u.activated = true and u.createdDate > :since", week),
            count("select count(distinct p.profile.id) from Plan p", null),
            count(
                "select count(p) from UserProfile p where exists (select 1 from FoodLog f where f.profile = p and f.createdAt > :since)" +
                " or exists (select 1 from WorkoutSet w where w.profile = p and w.createdAt > :since)" +
                " or exists (select 1 from ProgressLog l where l.profile = p and l.createdAt > :since)" +
                " or exists (select 1 from CoachMessage m where m.profile = p and m.createdAt > :since)",
                week
            ),
            count("select count(s) from Subscription s where s.status = '" + Subscription.TRIAL + "' and s.trialEndsAt > :since", Instant.now()),
            count("select count(s) from Subscription s where s.status in ('" + Subscription.ACTIVE + "', '" + Subscription.GRACE + "')", null),
            support.waiting()
        );
    }

    private long count(String jpql, Instant since) {
        var query = em.createQuery(jpql, Long.class);
        if (since != null) query.setParameter("since", since);
        return query.getSingleResult();
    }
}
