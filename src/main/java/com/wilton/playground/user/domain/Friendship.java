package com.wilton.playground.user.domain;

import com.wilton.playground.common.domain.AbstractTimestampEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.validation.constraints.NotNull;

@Entity
@Table(
        name = "friendship",
        uniqueConstraints = {@UniqueConstraint(name = "friendship_pair_key_uk", columnNames = "pair_key")},
        indexes = {
            @Index(name = "friendship_requester_status_idx", columnList = "requester_id, friendship_status"),
            @Index(name = "friendship_addressee_status_idx", columnList = "addressee_id, friendship_status"),
            @Index(name = "friendship_status_idx", columnList = "friendship_status")
        })
public class Friendship extends AbstractTimestampEntity<Long> {
    @Id
    @GeneratedValue(strategy = GenerationType.AUTO)
    @Column(name = "id")
    private Long id;

    /**
     * Canonical key: min(userA, userB) + ':' + max(userA, userB)
     * Guarantees bidirectional uniqueness at the DB level.
     */
    @NotNull
    @Column(name = "pair_key", updatable = false)
    private String pairKey;

    @NotNull
    @Column(name = "requester_id")
    private String requesterId;

    @NotNull
    @Column(name = "addressee_id")
    private String addresseeId;

    @Enumerated(EnumType.STRING)
    @NotNull
    @Column(name = "friendship_status")
    private FriendshipStatus friendshipStatus;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getPairKey() {
        return pairKey;
    }

    public String getRequesterId() {
        return requesterId;
    }

    public void setRequesterId(String requesterId) {
        this.requesterId = requesterId;
    }

    public String getAddresseeId() {
        return addresseeId;
    }

    public void setAddresseeId(String addresseeId) {
        this.addresseeId = addresseeId;
    }

    public void setFriendshipStatus(FriendshipStatus friendshipStatus) {
        this.friendshipStatus = friendshipStatus;
    }

    public FriendshipStatus getFriendshipStatus() {
        return friendshipStatus;
    }

    @PrePersist
    public void prePersist() {
        if (pairKey == null) {
            pairKey = buildPairKey(requesterId, addresseeId);
        }
    }

    public static String buildPairKey(String a, String b) {
        return (a.compareTo(b) < 0) ? a + ":" + b : b + ":" + a;
    }
}
