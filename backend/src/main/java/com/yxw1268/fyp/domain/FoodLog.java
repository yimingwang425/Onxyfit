package com.yxw1268.fyp.domain;

import jakarta.persistence.*;
import jakarta.validation.constraints.*;
import java.io.Serializable;
import java.time.Instant;
import java.time.LocalDate;

/**
 * One meal or snack the user logged: from a photo, a description, the planned meal, or the coach.
 * The photo itself is never stored.
 */
@Entity
@Table(name = "food_log")
public class FoodLog implements Serializable {

    private static final long serialVersionUID = 1L;

    public static final String PHOTO = "PHOTO";
    /** A meal the user often has, logged again without reading a photo. */
    public static final String USUAL = "USUAL";
    public static final String TEXT = "TEXT";
    public static final String PLAN = "PLAN";
    public static final String COACH = "COACH";
    /** Ordered from a menu: a dish the ordering assistant suggested. */
    public static final String MENU = "MENU";
    /** The user said they skipped this meal: an entry of nothing, so the slot is not taken as eaten as planned. */
    public static final String SKIPPED = "SKIPPED";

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

    /** breakfast, lunch, dinner, snack, or null when the user didn't say. */
    @Size(max = 16)
    @Column(name = "slot", length = 16)
    private String slot;

    /** A short name for the entry, e.g. "Chicken, rice and broccoli". */
    @NotNull
    @Size(max = 120)
    @Column(name = "title", length = 120, nullable = false)
    private String title;

    /** PHOTO, TEXT, PLAN (the planned meal, one tap) or COACH (said to the coach). */
    @NotNull
    @Size(max = 16)
    @Column(name = "source", length = 16, nullable = false)
    private String source;

    /** The items as logged: name, grams, kcal, macros, and whether the numbers came from the table. */
    @Size(max = 4000)
    @Column(name = "items_json", length = 4000)
    private String itemsJson;

    @NotNull
    @Column(name = "kcal", nullable = false)
    private Integer kcal;

    @Column(name = "protein_g")
    private Double proteinG;

    @Column(name = "carb_g")
    private Double carbG;

    @Column(name = "fat_g")
    private Double fatG;

    /** Share of the calories looked up in the nutrition table rather than estimated; null for planned meals. */
    @Column(name = "from_table")
    private Double fromTable;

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

    public String getSlot() {
        return slot;
    }

    public void setSlot(String slot) {
        this.slot = slot;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getSource() {
        return source;
    }

    public void setSource(String source) {
        this.source = source;
    }

    public String getItemsJson() {
        return itemsJson;
    }

    public void setItemsJson(String itemsJson) {
        this.itemsJson = itemsJson;
    }

    public Integer getKcal() {
        return kcal;
    }

    public void setKcal(Integer kcal) {
        this.kcal = kcal;
    }

    public Double getProteinG() {
        return proteinG;
    }

    public void setProteinG(Double proteinG) {
        this.proteinG = proteinG;
    }

    public Double getCarbG() {
        return carbG;
    }

    public void setCarbG(Double carbG) {
        this.carbG = carbG;
    }

    public Double getFatG() {
        return fatG;
    }

    public void setFatG(Double fatG) {
        this.fatG = fatG;
    }

    public Double getFromTable() {
        return fromTable;
    }

    public void setFromTable(Double fromTable) {
        this.fromTable = fromTable;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}
