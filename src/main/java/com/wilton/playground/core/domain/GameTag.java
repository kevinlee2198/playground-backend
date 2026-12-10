package com.wilton.playground.core.domain;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.Instant;
import org.springframework.data.domain.Persistable;

@Entity
@Table(name = "game_tag")
public class GameTag extends AbstractAuditingEntity<GameUserId> implements Persistable<GameUserId> {

    @EmbeddedId
    private GameUserId id;

    @Transient
    private boolean isNew = true;

    @Column(name = "tagged_by_id")
    private Long taggedById;

    @Column(name = "dismissed_at")
    private Instant dismissedAt;

    protected GameTag() {}

    public GameTag(Long gameId, Long userId, Long taggedById) {
        this.id = new GameUserId(gameId, userId);
        this.taggedById = taggedById;
    }

    @Override
    public GameUserId getId() {
        return id;
    }

    @Override
    public boolean isNew() {
        return isNew;
    }

    @PostPersist
    @PostLoad
    void markNotNew() {
        this.isNew = false;
    }

    public Long getTaggedById() {
        return taggedById;
    }

    public Instant getDismissedAt() {
        return dismissedAt;
    }
}
