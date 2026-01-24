package com.wilton.playground.user.domain;

import com.wilton.playground.common.domain.AbstractTimestampEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;

@Entity
@Table(
        name = "friendship",
        indexes = {
            @Index(name = "friendship_requester_status_idx", columnList = "requester_id, friendship_status"),
            @Index(name = "friendship_addressee_status_idx", columnList = "addressee_id, friendship_status"),
            @Index(name = "friendship_status_idx", columnList = "friendship_status")
        })
// This needs another unique index
/**
 * CREATE UNIQUE INDEX ux_friendship_requester_addressee
 * ON friendship (
 *         LEAST(requester_id, addressee_id),
 * GREATEST(requester_id, addressee_id)
 * );
 */

/**
 * ALTER TABLE friendship
 * ADD CONSTRAINT chk_no_self_friendship
 * CHECK (requester_id <> addressee_id);
 */
public class Friendship extends AbstractTimestampEntity<Long> {
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "friendship_seq_gen")
    @SequenceGenerator(name = "friendship_seq_gen", sequenceName = "friendship_seq", allocationSize = 50)
    @Column(name = "id")
    private Long id;

    @NotNull
    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "requester_id")
    private PlaygroundUser requester;

    @NotNull
    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "addressee_id")
    private PlaygroundUser addressee;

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

    public PlaygroundUser getRequester() {
        return requester;
    }

    public void setRequester(PlaygroundUser requester) {
        this.requester = requester;
    }

    public PlaygroundUser getAddressee() {
        return addressee;
    }

    public void setAddressee(PlaygroundUser addressee) {
        this.addressee = addressee;
    }

    public void setFriendshipStatus(FriendshipStatus friendshipStatus) {
        this.friendshipStatus = friendshipStatus;
    }

    public FriendshipStatus getFriendshipStatus() {
        return friendshipStatus;
    }
}
