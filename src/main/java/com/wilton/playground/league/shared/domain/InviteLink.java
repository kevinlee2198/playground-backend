package com.wilton.playground.league.shared.domain;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;

@Entity
@Table(name = "invite_link")
public class InviteLink extends AbstractAuditingEntity<Long> {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "invite_link_seq_gen")
    @SequenceGenerator(name = "invite_link_seq_gen", sequenceName = "invite_link_seq", allocationSize = 50)
    @Column(name = "id")
    private Long id;

    @NotNull
    @Column(name = "community_id", updatable = false)
    private Long communityId;

    @Column(name = "team_id", updatable = false)
    private Long teamId;

    @NotNull
    @Column(name = "created_by_id", updatable = false)
    private Long createdById;

    @NotNull
    @Column(name = "token", updatable = false)
    private String token;

    @NotNull
    @Column(name = "expires_at")
    private Instant expiresAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    protected InviteLink() {}

    public InviteLink(Long communityId, Long createdById, String token) {
        this.communityId = communityId;
        this.createdById = createdById;
        this.token = token;
    }

    public static InviteLink ofTeam(Long teamId, Long leagueId, Long createdById, String token) {
        InviteLink link = new InviteLink(leagueId, createdById, token);
        link.teamId = teamId;
        return link;
    }

    public Long getId() {
        return id;
    }

    public Long getCommunityId() {
        return communityId;
    }

    /** Null for the link of a league or a group itself. */
    public Long getTeamId() {
        return teamId;
    }

    public Long getCreatedById() {
        return createdById;
    }

    public String getToken() {
        return token;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(Instant expiresAt) {
        this.expiresAt = expiresAt;
    }

    public Instant getRevokedAt() {
        return revokedAt;
    }

    public void setRevokedAt(Instant revokedAt) {
        this.revokedAt = revokedAt;
    }
}
