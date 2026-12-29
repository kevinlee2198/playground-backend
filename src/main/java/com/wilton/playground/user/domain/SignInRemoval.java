package com.wilton.playground.user.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "sign_in_removal")
public class SignInRemoval {

    @Id
    @Column(name = "keycloak_sub")
    private String keycloakSub;

    @Column(name = "removed_at")
    private Instant removedAt;

    protected SignInRemoval() {}

    public SignInRemoval(String keycloakSub) {
        this.keycloakSub = keycloakSub;
    }

    public String getKeycloakSub() {
        return keycloakSub;
    }

    public Instant getRemovedAt() {
        return removedAt;
    }

    public void setRemovedAt(Instant removedAt) {
        this.removedAt = removedAt;
    }
}
