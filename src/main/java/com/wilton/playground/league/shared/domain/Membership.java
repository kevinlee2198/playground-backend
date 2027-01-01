package com.wilton.playground.league.shared.domain;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import com.wilton.playground.user.domain.Person;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Formula;

@Entity
@Table(name = "membership")
public class Membership extends AbstractAuditingEntity<Long> {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "membership_seq_gen")
    @SequenceGenerator(name = "membership_seq_gen", sequenceName = "membership_seq", allocationSize = 50)
    @Column(name = "id")
    private Long id;

    @NotNull
    @Column(name = "community_id", updatable = false)
    private Long communityId;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "person_id", updatable = false)
    private Person person;

    @NotNull
    @Column(name = "role")
    @Enumerated(EnumType.STRING)
    private MembershipRole role;

    @Formula("case when role = 'ADMIN' then 0 else 1 end")
    private int placeInList;

    @NotNull
    @Column(name = "joined_at", updatable = false)
    private Instant joinedAt;

    @Column(name = "ended_at")
    private Instant endedAt;

    @Column(name = "end_reason")
    @Enumerated(EnumType.STRING)
    private MembershipEndReason endReason;

    @Column(name = "request_id", updatable = false)
    private UUID requestId;

    protected Membership() {}

    public Membership(Long communityId, Person person, MembershipRole role, Instant joinedAt) {
        this.communityId = communityId;
        this.person = person;
        this.role = role;
        this.joinedAt = joinedAt;
    }

    public static Membership ofTypedName(Long communityId, Person person, Instant joinedAt, UUID requestId) {
        Membership membership = new Membership(communityId, person, MembershipRole.MEMBER, joinedAt);
        membership.requestId = requestId;
        return membership;
    }

    public void end(Instant endedAt, MembershipEndReason endReason) {
        this.endedAt = endedAt;
        this.endReason = endReason;
    }

    public void resume() {
        end(null, null);
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getCommunityId() {
        return communityId;
    }

    public Person getPerson() {
        return person;
    }

    public Long getUserId() {
        return person.getUserId();
    }

    public MembershipRole getRole() {
        return role;
    }

    public void setRole(MembershipRole role) {
        this.role = role;
    }

    public int getPlaceInList() {
        return placeInList;
    }

    public Instant getJoinedAt() {
        return joinedAt;
    }

    public Instant getEndedAt() {
        return endedAt;
    }

    public MembershipEndReason getEndReason() {
        return endReason;
    }
}
