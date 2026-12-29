package com.yxw1268.fyp.domain;

import jakarta.persistence.*;
import java.io.Serializable;
import java.time.Instant;
import java.time.LocalDate;
import org.hibernate.annotations.DynamicUpdate;

/**
 * The user's training squad: which AI partners, when they may write, and what the partners remember. One row per
 * user who ever had one: with partners in it the squad exists, without it was disbanded and only the chats are left.
 * Only changed columns are written: the talking updates its memory and turn while requests change the rest.
 */
@Entity
@DynamicUpdate
@Table(name = "squad")
public class Squad implements Serializable {

    private static final long serialVersionUID = 1L;

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "sequenceGenerator")
    @SequenceGenerator(name = "sequenceGenerator")
    @Column(name = "id")
    private Long id;

    @OneToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false, unique = true)
    private User user;

    /** One or two of milo, rhea, juno, kai, noa, separated by commas; empty when there is no squad now. */
    @Column(name = "partners", length = 40, nullable = false)
    private String partners;

    /** Who may not write first, in the same form. */
    @Column(name = "muted", length = 60)
    private String muted;

    /** When the user usually trains, on their clock; null when they have not said. */
    @Column(name = "train_hour")
    private Integer trainHour;

    /** Such as Asia/Singapore. */
    @Column(name = "zone", length = 64, nullable = false)
    private String zone;

    /** Whether anybody may write first at all. */
    @Column(name = "proactive", nullable = false)
    private boolean proactive;

    /** The day the user asked for quiet. */
    @Column(name = "quiet_date")
    private LocalDate quietDate;

    /** What the agents carry with them, as the meal service returned it (JSON). */
    @Column(name = "memory", columnDefinition = "TEXT")
    private String memory;

    /** The squads before this one, oldest first (JSON): the thread of their group chat, partners, from, to, sessions. */
    @Column(name = "past", columnDefinition = "TEXT")
    private String past;

    /** When the present squad was formed. */
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /** When the user last had the app open. */
    @Column(name = "seen_at", nullable = false)
    private Instant seenAt;

    /** The last training day talked over. */
    @Column(name = "after_date")
    private LocalDate afterDate;

    /** The last time the user said they were at the gym. */
    @Column(name = "arrived_at")
    private Instant arrivedAt;

    /** When the user last bumped fists over a message: an answer without words. */
    @Column(name = "reacted_at")
    private Instant reactedAt;

    /** The last day somebody could have written first, whether or not they did. */
    @Column(name = "reach_date")
    private LocalDate reachDate;

    /** The last missed training day the coach dealt with. */
    @Column(name = "missed_date")
    private LocalDate missedDate;

    /** The one message to a user who stopped coming has gone out: nothing more until they are back. */
    @Column(name = "away", nullable = false)
    private boolean away;

    /** Nobody writes first until then, after a message that needed the safety card. */
    @Column(name = "paused_until")
    private Instant pausedUntil;

    /** The thread somebody is typing in. */
    @Column(name = "busy_thread", length = 16)
    private String busyThread;

    /** Lets go by itself if the server stops halfway. */
    @Column(name = "busy_until")
    private Instant busyUntil;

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

    public String getPartners() {
        return partners;
    }

    public void setPartners(String partners) {
        this.partners = partners;
    }

    public String getMuted() {
        return muted;
    }

    public void setMuted(String muted) {
        this.muted = muted;
    }

    public Integer getTrainHour() {
        return trainHour;
    }

    public void setTrainHour(Integer trainHour) {
        this.trainHour = trainHour;
    }

    public String getZone() {
        return zone;
    }

    public void setZone(String zone) {
        this.zone = zone;
    }

    public boolean isProactive() {
        return proactive;
    }

    public void setProactive(boolean proactive) {
        this.proactive = proactive;
    }

    public LocalDate getQuietDate() {
        return quietDate;
    }

    public void setQuietDate(LocalDate quietDate) {
        this.quietDate = quietDate;
    }

    public String getMemory() {
        return memory;
    }

    public void setMemory(String memory) {
        this.memory = memory;
    }

    public String getPast() {
        return past;
    }

    public void setPast(String past) {
        this.past = past;
    }

    public Instant getReactedAt() {
        return reactedAt;
    }

    public void setReactedAt(Instant reactedAt) {
        this.reactedAt = reactedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getSeenAt() {
        return seenAt;
    }

    public void setSeenAt(Instant seenAt) {
        this.seenAt = seenAt;
    }

    public LocalDate getAfterDate() {
        return afterDate;
    }

    public void setAfterDate(LocalDate afterDate) {
        this.afterDate = afterDate;
    }

    public LocalDate getReachDate() {
        return reachDate;
    }

    public void setReachDate(LocalDate reachDate) {
        this.reachDate = reachDate;
    }

    public LocalDate getMissedDate() {
        return missedDate;
    }

    public void setMissedDate(LocalDate missedDate) {
        this.missedDate = missedDate;
    }

    public boolean isAway() {
        return away;
    }

    public void setAway(boolean away) {
        this.away = away;
    }

    public Instant getPausedUntil() {
        return pausedUntil;
    }

    public void setPausedUntil(Instant pausedUntil) {
        this.pausedUntil = pausedUntil;
    }

    public String getBusyThread() {
        return busyThread;
    }

    public void setBusyThread(String busyThread) {
        this.busyThread = busyThread;
    }

    public Instant getBusyUntil() {
        return busyUntil;
    }

    public void setBusyUntil(Instant busyUntil) {
        this.busyUntil = busyUntil;
    }

    public Instant getArrivedAt() {
        return arrivedAt;
    }

    public void setArrivedAt(Instant arrivedAt) {
        this.arrivedAt = arrivedAt;
    }
}
