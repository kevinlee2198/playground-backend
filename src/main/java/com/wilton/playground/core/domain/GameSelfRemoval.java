package com.wilton.playground.core.domain;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import org.springframework.data.domain.Persistable;

@Entity
@Table(name = "game_self_removal")
public class GameSelfRemoval extends AbstractAuditingEntity<GameUserId> implements Persistable<GameUserId> {

    @EmbeddedId
    private GameUserId id;

    @Transient
    private boolean isNew = true;

    protected GameSelfRemoval() {}

    public GameSelfRemoval(Long gameId, Long userId) {
        this.id = new GameUserId(gameId, userId);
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
}
