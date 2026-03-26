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
@Table(name = "follow_request")
public class FollowRequest extends AbstractTimestampEntity<Long> {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "follow_request_seq_gen")
    @SequenceGenerator(name = "follow_request_seq_gen", sequenceName = "follow_request_seq", allocationSize = 50)
    @Column(name = "id")
    private Long id;

    @NotNull
    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "requester_id", nullable = false)
    private PlaygroundUser requester;

    @NotNull
    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "target_id", nullable = false)
    private PlaygroundUser target;

    @Override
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

    public PlaygroundUser getTarget() {
        return target;
    }

    public void setTarget(PlaygroundUser target) {
        this.target = target;
    }
}
