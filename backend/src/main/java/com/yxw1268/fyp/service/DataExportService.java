package com.yxw1268.fyp.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yxw1268.fyp.domain.AgentToken;
import com.yxw1268.fyp.domain.AiFeedback;
import com.yxw1268.fyp.domain.CoachAction;
import com.yxw1268.fyp.domain.CoachMessage;
import com.yxw1268.fyp.domain.CoachNote;
import com.yxw1268.fyp.domain.FoodLog;
import com.yxw1268.fyp.domain.Plan;
import com.yxw1268.fyp.domain.ProgressLog;
import com.yxw1268.fyp.domain.ReviewReminder;
import com.yxw1268.fyp.domain.Squad;
import com.yxw1268.fyp.domain.SquadMessage;
import com.yxw1268.fyp.domain.Subscription;
import com.yxw1268.fyp.domain.SupportMessage;
import com.yxw1268.fyp.domain.SupportThread;
import com.yxw1268.fyp.domain.User;
import com.yxw1268.fyp.domain.UserProfile;
import com.yxw1268.fyp.domain.WeeklyReview;
import com.yxw1268.fyp.domain.WorkoutSet;
import jakarta.persistence.EntityManager;
import java.beans.PropertyDescriptor;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.BeanWrapper;
import org.springframework.beans.BeanWrapperImpl;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Everything we hold about one user, for them to download. Fields are read off the entities, so a new
 * one is included without anyone remembering to; secrets are named here and left out.
 */
@Service
@Transactional(readOnly = true)
public class DataExportService {

    /** Each kind of record, and how it leads to its user. */
    static final Map<Class<?>, String> OWNED = owned();

    private static final Set<String> SECRET = Set.of(
        "password",
        "activationKey",
        "resetKey",
        "resetDate",
        "tokenHash",
        "offToken",
        "createdBy",
        "lastModifiedBy",
        // how support works through its inbox, not something about the user
        "staffUnread",
        // when the review last asked the model; the note it found is exported as the coach's note
        "linkKey",
        "linkNoteId",
        "askedCount",
        // who is typing right now
        "busyThread",
        "busyUntil"
    );

    private final EntityManager em;
    private final ObjectMapper json;

    public DataExportService(EntityManager em, ObjectMapper json) {
        this.em = em;
        this.json = json;
    }

    private static Map<Class<?>, String> owned() {
        Map<Class<?>, String> m = new LinkedHashMap<>();
        m.put(User.class, "e.login");
        m.put(UserProfile.class, "e.user.login");
        m.put(Plan.class, "e.profile.user.login");
        m.put(ProgressLog.class, "e.profile.user.login");
        m.put(FoodLog.class, "e.profile.user.login");
        m.put(WorkoutSet.class, "e.profile.user.login");
        m.put(CoachMessage.class, "e.profile.user.login");
        m.put(CoachAction.class, "e.profile.user.login");
        m.put(CoachNote.class, "e.profile.user.login");
        m.put(WeeklyReview.class, "e.profile.user.login");
        m.put(AiFeedback.class, "e.profile.user.login");
        m.put(Subscription.class, "e.user.login");
        m.put(ReviewReminder.class, "e.user.login");
        m.put(AgentToken.class, "e.user.login");
        m.put(SupportThread.class, "e.user.login");
        m.put(SupportMessage.class, "e.thread.user.login");
        m.put(Squad.class, "e.user.login");
        m.put(SquadMessage.class, "e.squad.user.login");
        return m;
    }

    /** One list per kind of record, empty where there are none. */
    public Map<String, Object> export(String login) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("exportedAt", Instant.now());
        OWNED.forEach((type, owner) -> {
            List<?> rows = em
                .createQuery("select e from " + type.getSimpleName() + " e where " + owner + " = :login order by e.id", type)
                .setParameter("login", login)
                .getResultList();
            out.put(type.getSimpleName(), rows.stream().map(this::row).toList());
        });
        return out;
    }

    private Map<String, Object> row(Object entity) {
        Map<String, Object> row = new LinkedHashMap<>();
        BeanWrapper bean = new BeanWrapperImpl(entity);
        for (PropertyDescriptor p : bean.getPropertyDescriptors()) {
            String name = p.getName();
            // relations are not simple properties: the list a record is in already says whose it is
            if (p.getReadMethod() == null || "class".equals(name) || SECRET.contains(name) || !BeanUtils.isSimpleProperty(p.getPropertyType())) {
                continue;
            }
            Object value = bean.getPropertyValue(name);
            if (value != null) row.put(name, readable(value));
        }
        return row;
    }

    /** Text columns that hold JSON come out as JSON rather than as a string full of escapes. */
    private Object readable(Object value) {
        if (value instanceof String s && (s.startsWith("{") || s.startsWith("["))) {
            try {
                return json.readTree(s);
            } catch (JsonProcessingException e) {
                return s;
            }
        }
        return value;
    }
}
