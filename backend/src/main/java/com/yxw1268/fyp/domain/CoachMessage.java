package com.yxw1268.fyp.domain;

import jakarta.persistence.*;
import jakarta.validation.constraints.*;
import java.io.Serializable;
import java.time.Instant;

/**
 * One message of the conversation with the coach: the user's, or the coach's reply with the cards
 * shown under it (in payloadJson). Kept for 90 days.
 */
@Entity
@Table(name = "coach_message")
public class CoachMessage implements Serializable {

    private static final long serialVersionUID = 1L;

    public static final String USER = "user";
    public static final String COACH = "coach";

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "sequenceGenerator")
    @SequenceGenerator(name = "sequenceGenerator")
    @Column(name = "id")
    private Long id;

    @NotNull
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    private UserProfile profile;

    /** "user" or "coach". */
    @NotNull
    @Size(max = 16)
    @Column(name = "sender", length = 16, nullable = false)
    private String sender;

    @NotNull
    @Size(max = 2000)
    @Column(name = "content", length = 2000, nullable = false)
    private String content;

    /** For the coach's replies: answer, general, clarify, decline, medical, or unavailable. */
    @Size(max = 16)
    @Column(name = "kind", length = 16)
    private String kind;

    /** Suggestions, the page to open and the ids of the actions shown with a reply. */
    @Size(max = 4000)
    @Column(name = "payload_json", length = 4000)
    private String payloadJson;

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

    public String getSender() {
        return sender;
    }

    public void setSender(String sender) {
        this.sender = sender;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public String getKind() {
        return kind;
    }

    public void setKind(String kind) {
        this.kind = kind;
    }

    public String getPayloadJson() {
        return payloadJson;
    }

    public void setPayloadJson(String payloadJson) {
        this.payloadJson = payloadJson;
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
}
