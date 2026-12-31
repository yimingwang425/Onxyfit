package com.yxw1268.fyp.domain;

import jakarta.persistence.*;
import jakarta.validation.constraints.*;
import java.io.Serializable;
import java.time.Instant;
import java.time.LocalDate;

/**
 * One set the user did: the exercise, which set of it that day, and the load and reps (or seconds).
 * The next session's suggested loads are worked out from these.
 */
@Entity
@Table(name = "workout_set")
public class WorkoutSet implements Serializable {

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
    @Column(name = "log_date", nullable = false)
    private LocalDate logDate;

    /** The exercise's id in the exercise library. */
    @NotNull
    @Size(max = 40)
    @Column(name = "exercise_id", length = 40, nullable = false)
    private String exerciseId;

    /** 0 for the day's first set of this exercise. */
    @NotNull
    @Column(name = "set_index", nullable = false)
    private Integer setIndex;

    /** Load in kilograms (per dumbbell for one-dumbbell-per-hand exercises); null for bodyweight. */
    @Column(name = "weight_kg")
    private Double weightKg;

    @Column(name = "reps")
    private Integer reps;

    /** For timed exercises such as a plank. */
    @Column(name = "seconds")
    private Integer seconds;

    /**
     * How the set felt, when the user said: "target" (where it should be), "elsewhere:<place>"
     * (for example "elsewhere:lower_back") or "pain:<joint>". Null when they didn't say.
     */
    @Column(name = "feel", length = 40)
    private String feel;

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

    public LocalDate getLogDate() {
        return logDate;
    }

    public void setLogDate(LocalDate logDate) {
        this.logDate = logDate;
    }

    public String getExerciseId() {
        return exerciseId;
    }

    public void setExerciseId(String exerciseId) {
        this.exerciseId = exerciseId;
    }

    public Integer getSetIndex() {
        return setIndex;
    }

    public void setSetIndex(Integer setIndex) {
        this.setIndex = setIndex;
    }

    public Double getWeightKg() {
        return weightKg;
    }

    public void setWeightKg(Double weightKg) {
        this.weightKg = weightKg;
    }

    public Integer getReps() {
        return reps;
    }

    public void setReps(Integer reps) {
        this.reps = reps;
    }

    public Integer getSeconds() {
        return seconds;
    }

    public void setSeconds(Integer seconds) {
        this.seconds = seconds;
    }

    public String getFeel() {
        return feel;
    }

    public void setFeel(String feel) {
        this.feel = feel;
    }

    public boolean hurt() {
        return feel != null && feel.startsWith("pain:");
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}
