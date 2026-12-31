package com.yxw1268.fyp.domain;

import com.yxw1268.fyp.domain.enumeration.AiFeature;
import com.yxw1268.fyp.domain.enumeration.AiSignal;
import jakarta.persistence.*;
import jakarta.validation.constraints.*;
import java.io.Serializable;
import java.time.Instant;

/**
 * A user's reaction to something the AI made: a rating of a meal, or whether they accepted an
 * assistant proposal. These are the production quality signal that offline evals can't give.
 *
 * <p>The plan is referenced by id only: plans are replaced every week and feedback outlives them.
 */
@Entity
@Table(name = "ai_feedback")
public class AiFeedback implements Serializable {

    private static final long serialVersionUID = 1L;

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "sequenceGenerator")
    @SequenceGenerator(name = "sequenceGenerator")
    @Column(name = "id")
    private Long id;

    @NotNull
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    private UserProfile profile;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "feature", length = 32, nullable = false)
    private AiFeature feature;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "jhi_signal", length = 16, nullable = false)
    private AiSignal signal;

    /** Why, for a thumbs down: one of the codes in AiFeedbackService.REASONS. */
    @Size(max = 32)
    @Column(name = "reason", length = 32)
    private String reason;

    @Size(max = 280)
    @Column(name = "jhi_comment", length = 280)
    private String comment;

    /** What was rated, e.g. the meal's name or the kind of proposal. */
    @Size(max = 120)
    @Column(name = "subject", length = 120)
    private String subject;

    @Column(name = "plan_id")
    private Long planId;

    /** Where in the plan, e.g. "3:dinner", or the proposal id. */
    @Size(max = 64)
    @Column(name = "ref", length = 64)
    private String ref;

    /** Ties the feedback to the logs of the model calls behind it. */
    @Size(max = 64)
    @Column(name = "trace_id", length = 64)
    private String traceId;

    @NotNull
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public UserProfile getProfile() {
        return profile;
    }

    public void setProfile(UserProfile profile) {
        this.profile = profile;
    }

    public AiFeature getFeature() {
        return feature;
    }

    public void setFeature(AiFeature feature) {
        this.feature = feature;
    }

    public AiSignal getSignal() {
        return signal;
    }

    public void setSignal(AiSignal signal) {
        this.signal = signal;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public String getComment() {
        return comment;
    }

    public void setComment(String comment) {
        this.comment = comment;
    }

    public String getSubject() {
        return subject;
    }

    public void setSubject(String subject) {
        this.subject = subject;
    }

    public Long getPlanId() {
        return planId;
    }

    public void setPlanId(Long planId) {
        this.planId = planId;
    }

    public String getRef() {
        return ref;
    }

    public void setRef(String ref) {
        this.ref = ref;
    }

    public String getTraceId() {
        return traceId;
    }

    public void setTraceId(String traceId) {
        this.traceId = traceId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof AiFeedback)) {
            return false;
        }
        return getId() != null && getId().equals(((AiFeedback) o).getId());
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }

    @Override
    public String toString() {
        return "AiFeedback{id=" + id + ", feature=" + feature + ", signal=" + signal + ", reason=" + reason + "}";
    }
}
