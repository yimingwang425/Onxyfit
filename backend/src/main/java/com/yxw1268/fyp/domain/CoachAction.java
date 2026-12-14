package com.yxw1268.fyp.domain;

import jakarta.persistence.*;
import jakarta.validation.constraints.*;
import java.io.Serializable;
import java.time.Instant;

/**
 * A change the coach made or proposed. Low-risk changes (a check-in, a note) are APPLIED at once
 * and keep what is needed to undo them; others wait as PENDING until the user confirms or declines.
 */
@Entity
@Table(name = "coach_action")
public class CoachAction implements Serializable {

    private static final long serialVersionUID = 1L;

    public static final String APPLIED = "APPLIED";
    public static final String UNDONE = "UNDONE";
    public static final String PENDING = "PENDING";
    public static final String CONFIRMED = "CONFIRMED";
    public static final String DECLINED = "DECLINED";
    public static final String EXPIRED = "EXPIRED";
    public static final String FAILED = "FAILED";

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "sequenceGenerator")
    @SequenceGenerator(name = "sequenceGenerator")
    @Column(name = "id")
    private Long id;

    @NotNull
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    private UserProfile profile;

    /** The coach reply this action is shown with. */
    @Column(name = "message_id")
    private Long messageId;

    @NotNull
    @Size(max = 32)
    @Column(name = "tool", length = 32, nullable = false)
    private String tool;

    @NotNull
    @Size(max = 16)
    @Column(name = "status", length = 16, nullable = false)
    private String status;

    @Size(max = 2000)
    @Column(name = "args_json", length = 2000)
    private String argsJson;

    /** What the user is shown: title, lines and, for a meal swap, the new meal. */
    @Size(max = 8000)
    @Column(name = "preview_json", length = 8000)
    private String previewJson;

    /** The state before an applied change, to put back on undo. */
    @Size(max = 2000)
    @Column(name = "undo_json", length = 2000)
    private String undoJson;

    @Size(max = 64)
    @Column(name = "trace_id", length = 64)
    private String traceId;

    @NotNull
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /** Until when a proposal can be confirmed, or an applied change undone. */
    @Column(name = "expires_at")
    private Instant expiresAt;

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

    public Long getMessageId() {
        return messageId;
    }

    public void setMessageId(Long messageId) {
        this.messageId = messageId;
    }

    public String getTool() {
        return tool;
    }

    public void setTool(String tool) {
        this.tool = tool;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getArgsJson() {
        return argsJson;
    }

    public void setArgsJson(String argsJson) {
        this.argsJson = argsJson;
    }

    public String getPreviewJson() {
        return previewJson;
    }

    public void setPreviewJson(String previewJson) {
        this.previewJson = previewJson;
    }

    public String getUndoJson() {
        return undoJson;
    }

    public void setUndoJson(String undoJson) {
        this.undoJson = undoJson;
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

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(Instant expiresAt) {
        this.expiresAt = expiresAt;
    }
}
