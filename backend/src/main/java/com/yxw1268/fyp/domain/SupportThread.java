package com.yxw1268.fyp.domain;

import jakarta.persistence.*;
import java.io.Serializable;
import java.time.Instant;

/** A user's conversation with customer support. Everyone has at most one. */
@Entity
@Table(name = "support_thread")
public class SupportThread implements Serializable {

    private static final long serialVersionUID = 1L;

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "sequenceGenerator")
    @SequenceGenerator(name = "sequenceGenerator")
    @Column(name = "id")
    private Long id;

    @OneToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", unique = true, nullable = false)
    private User user;

    /** Settled. A new message from the user opens it again. */
    @Column(name = "closed", nullable = false)
    private boolean closed;

    /** Replies the user has not seen. */
    @Column(name = "user_unread", nullable = false)
    private int userUnread;

    /** Messages support has not seen. */
    @Column(name = "staff_unread", nullable = false)
    private int staffUnread;

    /** Whether support wrote last; if not and it is open, the user is waiting. */
    @Column(name = "last_from_staff", nullable = false)
    private boolean lastFromStaff;

    @Column(name = "preview", length = 120)
    private String preview;

    /** What the user last wrote from: language, app version, platform. */
    @Column(name = "client", length = 80)
    private String client;

    @Column(name = "last_message_at", nullable = false)
    private Instant lastMessageAt;

    /** When the user last had the conversation open. */
    @Column(name = "user_seen_at")
    private Instant userSeenAt;

    public Long getId() {
        return id;
    }

    public User getUser() {
        return user;
    }

    public void setUser(User user) {
        this.user = user;
    }

    public boolean isClosed() {
        return closed;
    }

    public void setClosed(boolean closed) {
        this.closed = closed;
    }

    public int getUserUnread() {
        return userUnread;
    }

    public void setUserUnread(int userUnread) {
        this.userUnread = userUnread;
    }

    public int getStaffUnread() {
        return staffUnread;
    }

    public void setStaffUnread(int staffUnread) {
        this.staffUnread = staffUnread;
    }

    public boolean isLastFromStaff() {
        return lastFromStaff;
    }

    public void setLastFromStaff(boolean lastFromStaff) {
        this.lastFromStaff = lastFromStaff;
    }

    public String getPreview() {
        return preview;
    }

    public void setPreview(String preview) {
        this.preview = preview;
    }

    public String getClient() {
        return client;
    }

    public void setClient(String client) {
        this.client = client;
    }

    public Instant getLastMessageAt() {
        return lastMessageAt;
    }

    public void setLastMessageAt(Instant lastMessageAt) {
        this.lastMessageAt = lastMessageAt;
    }

    public Instant getUserSeenAt() {
        return userSeenAt;
    }

    public void setUserSeenAt(Instant userSeenAt) {
        this.userSeenAt = userSeenAt;
    }
}
