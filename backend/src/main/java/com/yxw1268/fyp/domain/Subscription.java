package com.yxw1268.fyp.domain;

import jakarta.persistence.*;
import jakarta.validation.constraints.*;
import java.io.Serializable;
import java.time.Instant;

/**
 * An account's access to Pro: the free trial every account starts with and, once the user pays,
 * what the store last told us about the subscription. The store is the source of truth; this row
 * only mirrors its latest event, so a missed event is corrected by the next one.
 */
@Entity
@Table(name = "subscription")
public class Subscription implements Serializable {

    private static final long serialVersionUID = 1L;

    /** In the free trial, not paid. */
    public static final String TRIAL = "TRIAL";
    /** Paid and renewing, or cancelled but paid until {@link #periodEndsAt}. */
    public static final String ACTIVE = "ACTIVE";
    /** A renewal payment failed; the store keeps access open while it retries. */
    public static final String GRACE = "GRACE";
    /** No longer paid: the free plan. */
    public static final String EXPIRED = "EXPIRED";

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "sequenceGenerator")
    @SequenceGenerator(name = "sequenceGenerator")
    @Column(name = "id")
    private Long id;

    @NotNull
    @OneToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", unique = true, nullable = false)
    private User user;

    /** What the payment provider knows the account by: random, never the login or email. */
    @NotNull
    @Size(max = 36)
    @Column(name = "billing_id", length = 36, nullable = false, unique = true)
    private String billingId;

    @NotNull
    @Size(max = 16)
    @Column(name = "status", length = 16, nullable = false)
    private String status;

    /** The store's product, e.g. onyxfit_pro_yearly. */
    @Size(max = 64)
    @Column(name = "product", length = 64)
    private String product;

    /** APP_STORE, PLAY_STORE, STRIPE, PROMOTIONAL, ... as the provider names it. */
    @Size(max = 24)
    @Column(name = "store", length = 24)
    private String store;

    @NotNull
    @Column(name = "trial_ends_at", nullable = false)
    private Instant trialEndsAt;

    @Column(name = "period_ends_at")
    private Instant periodEndsAt;

    @Column(name = "will_renew")
    private Boolean willRenew;

    /** When the latest store event applied here happened, so an older one arriving late is ignored. */
    @Column(name = "last_event_at")
    private Instant lastEventAt;

    @NotNull
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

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

    public String getBillingId() {
        return billingId;
    }

    public void setBillingId(String billingId) {
        this.billingId = billingId;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getProduct() {
        return product;
    }

    public void setProduct(String product) {
        this.product = product;
    }

    public String getStore() {
        return store;
    }

    public void setStore(String store) {
        this.store = store;
    }

    public Instant getTrialEndsAt() {
        return trialEndsAt;
    }

    public void setTrialEndsAt(Instant trialEndsAt) {
        this.trialEndsAt = trialEndsAt;
    }

    public Instant getPeriodEndsAt() {
        return periodEndsAt;
    }

    public void setPeriodEndsAt(Instant periodEndsAt) {
        this.periodEndsAt = periodEndsAt;
    }

    public Boolean getWillRenew() {
        return willRenew;
    }

    public void setWillRenew(Boolean willRenew) {
        this.willRenew = willRenew;
    }

    public Instant getLastEventAt() {
        return lastEventAt;
    }

    public void setLastEventAt(Instant lastEventAt) {
        this.lastEventAt = lastEventAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }
}
