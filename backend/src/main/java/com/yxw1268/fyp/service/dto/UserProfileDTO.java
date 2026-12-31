package com.yxw1268.fyp.service.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.yxw1268.fyp.domain.enumeration.ActivityLevel;
import com.yxw1268.fyp.domain.enumeration.CookingEffort;
import com.yxw1268.fyp.domain.enumeration.DietPref;
import com.yxw1268.fyp.domain.enumeration.Goal;
import com.yxw1268.fyp.domain.enumeration.MetabolicProfile;
import jakarta.validation.constraints.*;
import java.io.Serializable;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * A DTO for the {@link com.yxw1268.fyp.domain.UserProfile} entity.
 */
@SuppressWarnings("common-java:DuplicatedBlocks")
public class UserProfileDTO implements Serializable {

    private Long id;

    /** From 16: a younger user's health data would need a parent's consent (GDPR art. 8, PIPL art. 31). */
    @NotNull
    @Min(value = 16)
    @Max(value = 100)
    private Integer age;

    @NotNull
    @DecimalMin(value = "80")
    @DecimalMax(value = "380")
    private BigDecimal heightCm;

    @NotNull
    private BigDecimal weightKg;

    @NotNull
    private ActivityLevel activityLevel;

    @NotNull
    private Goal goal;

    @NotNull
    private DietPref dietPref;

    @NotNull
    private MetabolicProfile metabolicProfile;

    @NotNull
    private Instant createdAt;

    private CookingEffort cookingEffort;

    @Size(max = 255)
    private String allergies;

    @Size(max = 500)
    private String foodDislikes;

    /** Training days a week, 2-6; null until set up. */
    @Min(2)
    @Max(6)
    private Integer trainingDays;

    /** How long a session may take, in minutes; null until set up. */
    @Min(15)
    @Max(120)
    private Integer sessionMinutes;

    /** Comma-separated equipment codes from the exercise library; empty for bodyweight only, null until set up. */
    @Size(max = 200)
    private String equipment;

    /** 1 new to training, 2 trains regularly, 3 experienced; null until set up. */
    @Min(1)
    @Max(3)
    private Integer experience;

    /** Comma-separated joints that hurt (knee, lower_back, shoulder, wrist, elbow). */
    @Size(max = 100)
    private String injuries;

    /** Exercises the user replaced, as a JSON object from the replaced exercise's id to its replacement's. */
    @Size(max = 2000)
    private String exerciseSwaps;

    private String exerciseSettings;

    /** kg or lb, for loads; null means kg. */
    @Size(max = 8)
    private String unitSystem;

    /** The app's language (en, zh), for content written on the server; null means English. */
    @Size(max = 8)
    private String locale;

    /**
     * The version of the privacy policy under which the user agreed to us using this data. Needed to
     * create a profile; only ever read from the request.
     */
    @Size(max = 20)
    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    private String healthConsent;

    @NotNull
    private UserDTO user;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Integer getAge() {
        return age;
    }

    public void setAge(Integer age) {
        this.age = age;
    }

    public BigDecimal getHeightCm() {
        return heightCm;
    }

    public void setHeightCm(BigDecimal heightCm) {
        this.heightCm = heightCm;
    }

    public BigDecimal getWeightKg() {
        return weightKg;
    }

    public void setWeightKg(BigDecimal weightKg) {
        this.weightKg = weightKg;
    }

    public ActivityLevel getActivityLevel() {
        return activityLevel;
    }

    public void setActivityLevel(ActivityLevel activityLevel) {
        this.activityLevel = activityLevel;
    }

    public Goal getGoal() {
        return goal;
    }

    public void setGoal(Goal goal) {
        this.goal = goal;
    }

    public DietPref getDietPref() {
        return dietPref;
    }

    public void setDietPref(DietPref dietPref) {
        this.dietPref = dietPref;
    }

    public MetabolicProfile getMetabolicProfile() {
        return metabolicProfile;
    }

    public void setMetabolicProfile(MetabolicProfile metabolicProfile) {
        this.metabolicProfile = metabolicProfile;
    }

    public CookingEffort getCookingEffort() {
        return cookingEffort;
    }

    public void setCookingEffort(CookingEffort cookingEffort) {
        this.cookingEffort = cookingEffort;
    }

    public String getAllergies() {
        return allergies;
    }

    public void setAllergies(String allergies) {
        this.allergies = allergies;
    }

    public String getFoodDislikes() {
        return foodDislikes;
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

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public UserDTO getUser() {
        return user;
    }

    public void setUser(UserDTO user) {
        this.user = user;
    }

    public String getHealthConsent() {
        return healthConsent;
    }

    public void setHealthConsent(String healthConsent) {
        this.healthConsent = healthConsent;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof UserProfileDTO)) {
            return false;
        }

        UserProfileDTO userProfileDTO = (UserProfileDTO) o;
        if (this.id == null) {
            return false;
        }
        return Objects.equals(this.id, userProfileDTO.id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(this.id);
    }

    // prettier-ignore
    @Override
    public String toString() {
        return "UserProfileDTO{" +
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
            ", user=" + getUser() +
            "}";
    }
}
