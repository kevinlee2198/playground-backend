package com.wilton.playground.core.domain.sport;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.ParticipationType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapsId;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import java.util.Optional;

/**
 * Baseball-specific game metadata.
 * Baseball has no format variants — it is always a team sport with no capped team size.
 * Uses game_id as both PK and FK via @MapsId.
 */
@Entity
@Table(name = "baseball_game_metadata")
public final class BaseballGameMetadata extends AbstractAuditingEntity<Long> implements GameMetadataEntity {

    @Id
    private Long id;

    @OneToOne(fetch = FetchType.LAZY)
    @MapsId
    @JoinColumn(name = "game_id")
    private Game game;

    @Column(name = "innings")
    private Integer innings;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Game getGame() {
        return game;
    }

    public void setGame(Game game) {
        this.game = game;
    }

    @Override
    public ParticipationType getParticipationType() {
        return ParticipationType.TEAM;
    }

    @Override
    public Optional<Integer> getMaxTeamSize() {
        return Optional.empty();
    }

    public Integer getInnings() {
        return innings;
    }

    public void setInnings(Integer innings) {
        this.innings = innings;
    }
}
