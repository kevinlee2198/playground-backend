package com.wilton.playground.user.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;

/**
 * A user's secret for calendar feed URLs. Written only through the native upserts on {@code
 * UserIcalTokenRepository}; kept off {@link PlaygroundUser} so saving the user row never touches it.
 */
@Entity
@Table(name = "user_ical_token")
public class UserIcalToken {

    @Id
    @Column(name = "user_id")
    private Long userId;

    @NotNull
    @Column(name = "token")
    private String token;

    @NotNull
    @Column(name = "created_at")
    private Instant createdAt = Instant.now();

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public String getToken() {
        return token;
    }

    public void setToken(String token) {
        this.token = token;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}
