package com.yxw1268.fyp.domain;

import jakarta.persistence.*;
import java.io.Serializable;
import java.time.Instant;

/** One message of a support conversation. */
@Entity
@Table(name = "support_message")
public class SupportMessage implements Serializable {

    private static final long serialVersionUID = 1L;

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "sequenceGenerator")
    @SequenceGenerator(name = "sequenceGenerator")
    @Column(name = "id")
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "thread_id", nullable = false)
    private SupportThread thread;

    @Column(name = "from_staff", nullable = false)
    private boolean fromStaff;

    @Column(name = "content", length = 2000, nullable = false)
    private String content;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public Long getId() {
        return id;
    }

    public SupportThread getThread() {
        return thread;
    }

    public void setThread(SupportThread thread) {
        this.thread = thread;
    }

    public boolean isFromStaff() {
        return fromStaff;
    }

    public void setFromStaff(boolean fromStaff) {
        this.fromStaff = fromStaff;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}
