package com.wilton.playground.user.domain;

import com.wilton.playground.common.domain.AbstractTimestampEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;

@Entity
@Table(name = "follow")
public class Follow extends AbstractTimestampEntity<Long> {
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "follow_seq_gen")
    @SequenceGenerator(name = "follow_seq_gen", sequenceName = "follow_seq", allocationSize = 50)
    @Column(name = "id")
    private Long id;

    @NotNull
    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "follower_id", nullable = false)
    private PlaygroundUser follower;

    @NotNull
    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "following_id", nullable = false)
    private PlaygroundUser following;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public PlaygroundUser getFollower() {
        return follower;
    }

    public void setFollower(PlaygroundUser follower) {
        this.follower = follower;
    }

    public PlaygroundUser getFollowing() {
        return following;
    }

    public void setFollowing(PlaygroundUser following) {
        this.following = following;
    }
}
