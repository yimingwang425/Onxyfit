package com.yxw1268.fyp.domain;

import jakarta.persistence.*;
import jakarta.validation.constraints.*;
import java.io.Serializable;
import java.time.Instant;
import java.time.LocalDate;

/**
 * What a user chose to work on in a week, and which of the coach's notes explains a pattern found in
 * the review of the week before. The review itself is not stored: it is worked out from the logs, so what is logged late still counts.
 */
@Entity
@Table(name = "weekly_review")
public class WeeklyReview implements Serializable {

    private static final long serialVersionUID = 1L;

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "sequenceGenerator")
    @SequenceGenerator(name = "sequenceGenerator")
    @Column(name = "id")
    private Long id;

    @NotNull
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    private UserProfile profile;

    /** The Sunday the week the focus is for starts on; the review is of the week before. */
    @NotNull
    @Column(name = "week_start", nullable = false)
    private LocalDate weekStart;

    /** One of {@link com.yxw1268.fyp.service.plan.WeekReview#KINDS}, or null when nothing is chosen. */
    @Size(max = 16)
    @Column(name = "focus_kind", length = 16)
    private String focusKind;

    @Column(name = "focus_target")
    private Integer focusTarget;

    /** The finding a note explains, and the note; both null when none does. */
    @Size(max = 24)
    @Column(name = "link_code", length = 24)
    private String linkCode;

    @Column(name = "link_note_id")
    private Long linkNoteId;

    /** Stands for the patterns and notes the model was asked about: with others its answer is out of date. */
    @Size(max = 64)
    @Column(name = "link_key", length = 64)
    private String linkKey;

    /** How often the model was asked for this week, which is limited. */
    @Column(name = "asked_count", nullable = false)
    private int askedCount;

    @NotNull
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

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

    public LocalDate getWeekStart() {
        return weekStart;
    }

    public void setWeekStart(LocalDate weekStart) {
        this.weekStart = weekStart;
    }

    public String getFocusKind() {
        return focusKind;
    }

    public void setFocusKind(String focusKind) {
        this.focusKind = focusKind;
    }

    public Integer getFocusTarget() {
        return focusTarget;
    }

    public void setFocusTarget(Integer focusTarget) {
        this.focusTarget = focusTarget;
    }

    public String getLinkCode() {
        return linkCode;
    }

    public void setLinkCode(String linkCode) {
        this.linkCode = linkCode;
    }

    public Long getLinkNoteId() {
        return linkNoteId;
    }

    public void setLinkNoteId(Long linkNoteId) {
        this.linkNoteId = linkNoteId;
    }

    public String getLinkKey() {
        return linkKey;
    }

    public void setLinkKey(String linkKey) {
        this.linkKey = linkKey;
    }

    public int getAskedCount() {
        return askedCount;
    }

    public void setAskedCount(int askedCount) {
        this.askedCount = askedCount;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }
}
