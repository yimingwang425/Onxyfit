package com.yxw1268.fyp.domain;

import com.yxw1268.fyp.domain.enumeration.ActivityLevel;
import com.yxw1268.fyp.domain.enumeration.CookingEffort;
import com.yxw1268.fyp.domain.enumeration.DietPref;
import com.yxw1268.fyp.domain.enumeration.Goal;
import com.yxw1268.fyp.domain.enumeration.MetabolicProfile;
import jakarta.persistence.*;
import jakarta.validation.constraints.*;
import java.io.Serializable;
import java.math.BigDecimal;
import java.time.Instant;
import org.hibernate.annotations.Cache;
import org.hibernate.annotations.CacheConcurrencyStrategy;

/**
 * A UserProfile.
 */
@Entity
@Table(name = "user_profile")
@Cache(usage = CacheConcurrencyStrategy.READ_WRITE)
@SuppressWarnings("common-java:DuplicatedBlocks")
public class UserProfile implements Serializable {

    private static final long serialVersionUID = 1L;

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "sequenceGenerator")
    @SequenceGenerator(name = "sequenceGenerator")
    @Column(name = "id")
    private Long id;

    @NotNull
    @Min(value = 10)
    @Max(value = 100)
    @Column(name = "age", nullable = false)
    private Integer age;

    @NotNull
    @DecimalMin(value = "80")
    @DecimalMax(value = "380")
    @Column(name = "height_cm", precision = 21, scale = 2, nullable = false)
    private BigDecimal heightCm;

    @NotNull
    @Column(name = "weight_kg", precision = 21, scale = 2, nullable = false)
    private BigDecimal weightKg;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "activity_level", nullable = false)
    private ActivityLevel activityLevel;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "goal", nullable = false)
    private Goal goal;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "diet_pref", nullable = false)
    private DietPref dietPref;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "metabolic_profile", nullable = false)
    private MetabolicProfile metabolicProfile;

    @NotNull
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "cooking_effort")
    private CookingEffort cookingEffort;

    /** Comma-separated {@link com.yxw1268.fyp.domain.enumeration.Allergen} codes. */
    @Size(max = 255)
    @Column(name = "allergies")
    private String allergies;

    /** Comma-separated foods the user doesn't want in their meal plan. */
    @Size(max = 500)
    @Column(name = "food_dislikes", length = 500)
    private String foodDislikes;

    /** Training days a week, 2-6; null until set up. */
    @Min(2)
    @Max(6)
    @Column(name = "training_days")
    private Integer trainingDays;

    /** How long a session may take, in minutes; null until set up. */
    @Min(15)
    @Max(120)
    @Column(name = "session_minutes")
    private Integer sessionMinutes;

    /** Comma-separated equipment codes from the exercise library; empty for bodyweight only, null until set up. */
    @Size(max = 200)
    @Column(name = "equipment", length = 200)
    private String equipment;

    /** 1 new to training, 2 trains regularly, 3 experienced; null until set up. */
    @Min(1)
    @Max(3)
    @Column(name = "experience")
    private Integer experience;

    /** Comma-separated joints that hurt (knee, lower_back, shoulder, wrist, elbow). */
    @Size(max = 100)
    @Column(name = "injuries", length = 100)
    private String injuries;

    /** Exercises the user replaced, as a JSON object from the replaced exercise's id to its replacement's. */
    @Size(max = 2000)
    @Column(name = "exercise_swaps", length = 2000)
    private String exerciseSwaps;

    /** How the user sets up each exercise (seat height, grip...), as JSON: {"lat_pulldown": {"seat": "4"}}. */
    @Column(name = "exercise_settings", length = 4000)
    private String exerciseSettings;

    /** kg or lb, for loads; null means kg. */
    @Size(max = 8)
    @Column(name = "unit_system", length = 8)
    private String unitSystem;

    /** The plan must not cut calories (pregnancy or an eating disorder history; which one is not stored). */
    @Column(name = "care_mode")
    private Boolean careMode;

    /** When the user read the health notice; null if never. */
    @Column(name = "health_notice_at")
    private Instant healthNoticeAt;

    /** When the user agreed to us using their body and health data, and to which version of the privacy policy. */
    @Column(name = "health_consent_at")
    private Instant healthConsentAt;

    @Size(max = 20)
    @Column(name = "privacy_version", length = 20)
    private String privacyVersion;

    /** When the user agreed to their data being sent to the AI model provider; null if not, or withdrawn. */
    @Column(name = "ai_consent_at")
    private Instant aiConsentAt;

    /** The app's language (en, zh), for content written on the server; null means English. */
    @Size(max = 8)
    @Column(name = "locale", length = 8)
    private String locale;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @NotNull
    @JoinColumn(unique = true)
    private User user;

    // jhipster-needle-entity-add-field - JHipster will add fields here

    public Long getId() {
        return this.id;
    }

    public UserProfile id(Long id) {
        this.setId(id);
        return this;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Boolean getCareMode() {
        return this.careMode;
    }

    public void setCareMode(Boolean careMode) {
        this.careMode = careMode;
    }

    public Instant getHealthNoticeAt() {
        return this.healthNoticeAt;
    }

    public void setHealthNoticeAt(Instant healthNoticeAt) {
        this.healthNoticeAt = healthNoticeAt;
    }

    public Instant getHealthConsentAt() {
        return this.healthConsentAt;
    }

    public void setHealthConsentAt(Instant healthConsentAt) {
        this.healthConsentAt = healthConsentAt;
    }

    public String getPrivacyVersion() {
        return this.privacyVersion;
    }

    public void setPrivacyVersion(String privacyVersion) {
        this.privacyVersion = privacyVersion;
    }

    public Instant getAiConsentAt() {
        return this.aiConsentAt;
    }

    public void setAiConsentAt(Instant aiConsentAt) {
        this.aiConsentAt = aiConsentAt;
    }

    public Integer getAge() {
        return this.age;
    }

    public UserProfile age(Integer age) {
        this.setAge(age);
        return this;
    }

    public void setAge(Integer age) {
        this.age = age;
    }

    public BigDecimal getHeightCm() {
        return this.heightCm;
    }

    public UserProfile heightCm(BigDecimal heightCm) {
        this.setHeightCm(heightCm);
        return this;
    }

    public void setHeightCm(BigDecimal heightCm) {
        this.heightCm = heightCm;
    }

    public BigDecimal getWeightKg() {
        return this.weightKg;
    }

    public UserProfile weightKg(BigDecimal weightKg) {
        this.setWeightKg(weightKg);
        return this;
    }

    public void setWeightKg(BigDecimal weightKg) {
        this.weightKg = weightKg;
    }

    public ActivityLevel getActivityLevel() {
        return this.activityLevel;
    }

    public UserProfile activityLevel(ActivityLevel activityLevel) {
        this.setActivityLevel(activityLevel);
        return this;
    }

    public void setActivityLevel(ActivityLevel activityLevel) {
        this.activityLevel = activityLevel;
    }

    public Goal getGoal() {
        return this.goal;
    }

    public UserProfile goal(Goal goal) {
        this.setGoal(goal);
        return this;
    }

    public void setGoal(Goal goal) {
        this.goal = goal;
    }

    public DietPref getDietPref() {
        return this.dietPref;
    }

    public UserProfile dietPref(DietPref dietPref) {
        this.setDietPref(dietPref);
        return this;
    }

    public void setDietPref(DietPref dietPref) {
        this.dietPref = dietPref;
    }

    public MetabolicProfile getMetabolicProfile() {
        return this.metabolicProfile;
    }

    public UserProfile metabolicProfile(MetabolicProfile metabolicProfile) {
        this.setMetabolicProfile(metabolicProfile);
        return this;
    }

    public void setMetabolicProfile(MetabolicProfile metabolicProfile) {
        this.metabolicProfile = metabolicProfile;
    }

    public Instant getCreatedAt() {
        return this.createdAt;
    }

    public UserProfile createdAt(Instant createdAt) {
        this.setCreatedAt(createdAt);
        return this;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public User getUser() {
        return this.user;
    }

    public void setUser(User user) {
        this.user = user;
    }

    public UserProfile user(User user) {
        this.setUser(user);
        return this;
    }

    public CookingEffort getCookingEffort() {
        return this.cookingEffort;
    }

    public void setCookingEffort(CookingEffort cookingEffort) {
        this.cookingEffort = cookingEffort;
    }

    public String getAllergies() {
        return this.allergies;
    }

    public void setAllergies(String allergies) {
        this.allergies = allergies;
    }

    public String getFoodDislikes() {
        return this.foodDislikes;
    }

    public void setFoodDislikes(String foodDislikes) {
        this.foodDislikes = foodDislikes;
    }

    public Integer getTrainingDays() {
        return trainingDays;
    }

    public void setTrainingDays(Integer trainingDays) {
        this.trainingDays = trainingDays;
    }

    public Integer getSessionMinutes() {
        return sessionMinutes;
    }

    public void setSessionMinutes(Integer sessionMinutes) {
        this.sessionMinutes = sessionMinutes;
    }

    public String getEquipment() {
        return equipment;
    }

    public void setEquipment(String equipment) {
        this.equipment = equipment;
    }

    public Integer getExperience() {
        return experience;
    }

    public void setExperience(Integer experience) {
        this.experience = experience;
    }

    public String getInjuries() {
        return injuries;
    }

    public void setInjuries(String injuries) {
        this.injuries = injuries;
    }

    public String getExerciseSwaps() {
        return exerciseSwaps;
    }

    public void setExerciseSwaps(String exerciseSwaps) {
        this.exerciseSwaps = exerciseSwaps;
    }

    public String getExerciseSettings() {
        return exerciseSettings;
    }

    public void setExerciseSettings(String exerciseSettings) {
        this.exerciseSettings = exerciseSettings;
    }

    public String getUnitSystem() {
        return unitSystem;
    }

    public void setUnitSystem(String unitSystem) {
        this.unitSystem = unitSystem;
    }

    public String getLocale() {
        return locale;
    }

    public void setLocale(String locale) {
        this.locale = locale;
    }

    // jhipster-needle-entity-add-getters-setters - JHipster will add getters and setters here

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof UserProfile)) {
            return false;
        }
        return getId() != null && getId().equals(((UserProfile) o).getId());
    }

    @Override
    public int hashCode() {
        // see https://vladmihalcea.com/how-to-implement-equals-and-hashcode-using-the-jpa-entity-identifier/
        return getClass().hashCode();
    }

    // prettier-ignore
    @Override
    public String toString() {
        return "UserProfile{" +
            "id=" + getId() +
            ", age=" + getAge() +
            ", heightCm=" + getHeightCm() +
            ", weightKg=" + getWeightKg() +
            ", activityLevel='" + getActivityLevel() + "'" +
            ", goal='" + getGoal() + "'" +
            ", dietPref='" + getDietPref() + "'" +
            ", metabolicProfile='" + getMetabolicProfile() + "'" +
            ", createdAt='" + getCreatedAt() + "'" +
            ", allergies='" + getAllergies() + "'" +
            ", foodDislikes='" + getFoodDislikes() + "'" +
            "}";
    }
}
