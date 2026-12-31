package com.yxw1268.fyp.domain;

import jakarta.persistence.*;
import jakarta.validation.constraints.*;
import java.io.Serializable;
import java.time.Instant;
import java.time.LocalDate;

/**
 * The user asked for an email on Sundays when last week's review is ready. A row means it is on; turning
 * it off deletes the row. Reminders on the phone are set by the app itself and never reach the server.
 */
@Entity
@Table(name = "review_reminder")
public class ReviewReminder implements Serializable {

    private static final long serialVersionUID = 1L;

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "sequenceGenerator")
    @SequenceGenerator(name = "sequenceGenerator")
    @Column(name = "id")
    private Long id;

    @NotNull
    @OneToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false, unique = true)
    private User user;

    /** The hour of the day, where the user is. */
    @Column(name = "send_hour", nullable = false)
    private int hour;

    /** Such as Asia/Singapore. */
    @NotNull
    @Size(max = 64)
    @Column(name = "zone", length = 64, nullable = false)
    private String zone;

    /** Turns this reminder off from the email without signing in, and can do nothing else. */
    @NotNull
    @Size(max = 64)
    @Column(name = "off_token", length = 64, nullable = false, unique = true)
    private String offToken;

    /** The last Sunday dealt with: sent, or nothing to send. */
    @Column(name = "last_sunday")
    private LocalDate lastSunday;

    /** When the user turned it on. */
    @NotNull
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public User getUser() {
        return user;
    }

    public void setUser(User user) {
        this.user = user;
    }

    public int getHour() {
        return hour;
    }

    public void setHour(int hour) {
        this.hour = hour;
    }

    public String getZone() {
        return zone;
    }

    public void setZone(String zone) {
        this.zone = zone;
    }

    public String getOffToken() {
        return offToken;
    }

    public void setOffToken(String offToken) {
        this.offToken = offToken;
    }

    public LocalDate getLastSunday() {
        return lastSunday;
    }

    public void setLastSunday(LocalDate lastSunday) {
        this.lastSunday = lastSunday;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}
