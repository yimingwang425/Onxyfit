package com.yxw1268.fyp.domain;

import jakarta.persistence.*;
import java.io.Serializable;
import java.time.Instant;

/** One message in a chat of the training squad. */
@Entity
@Table(name = "squad_message")
public class SquadMessage implements Serializable {

    private static final long serialVersionUID = 1L;

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "sequenceGenerator")
    @SequenceGenerator(name = "sequenceGenerator")
    @Column(name = "id")
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "squad_id", nullable = false)
    private Squad squad;

    /** "group", the partner of a one-to-one chat, or "group-2" for the group of the second squad there was before. */
    @Column(name = "thread", length = 16, nullable = false)
    private String thread;

    /** "user", "coach" or a partner; "app" for the safety card. */
    @Column(name = "sender", length = 16, nullable = false)
    private String sender;

    /** type or tap from the user; act, say, ask_user, ask_coach, bet, keep from the squad; held for what the partners never see. */
    @Column(name = "kind", length = 16, nullable = false)
    private String kind;

    @Column(name = "content", length = 600, nullable = false)
    private String content;

    /** What is shown with it (JSON): stage, prop, steps, options, chosen, board, bet, keep, fist, danger. */
    @Column(name = "payload", columnDefinition = "TEXT")
    private String payload;

    /** Written without the user having done anything first. */
    @Column(name = "proactive", nullable = false)
    private boolean proactive;

    @Column(name = "seen", nullable = false)
    private boolean seen;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public Long getId() {
        return id;
    }

    public Squad getSquad() {
        return squad;
    }

    public void setSquad(Squad squad) {
        this.squad = squad;
    }

    public String getThread() {
        return thread;
    }

    public void setThread(String thread) {
        this.thread = thread;
    }

    public String getSender() {
        return sender;
    }

    public void setSender(String sender) {
        this.sender = sender;
    }

    public String getKind() {
        return kind;
    }

    public void setKind(String kind) {
        this.kind = kind;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public String getPayload() {
        return payload;
    }

    public void setPayload(String payload) {
        this.payload = payload;
    }

    public boolean isProactive() {
        return proactive;
    }

    public void setProactive(boolean proactive) {
        this.proactive = proactive;
    }

    public boolean isSeen() {
        return seen;
    }

    public void setSeen(boolean seen) {
        this.seen = seen;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}
