package com.wilton.playground.core.domain.sport;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.ParticipationType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapsId;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

@Entity
@Table(name = "tennis_game_metadata")
public final class TennisGameMetadata extends AbstractAuditingEntity<Long> implements GameMetadataEntity {

    @Id
    private Long id;

    @OneToOne(fetch = FetchType.LAZY)
    @MapsId
    @JoinColumn(name = "game_id")
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Game game;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "format", updatable = false)
    private TennisFormat format;

    @Column(name = "best_of")
    private Integer bestOf;

    @Column(name = "tiebreak_final_set")
    private Boolean tiebreakFinalSet;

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

    public TennisFormat getFormat() {
        return format;
    }

    public void setFormat(TennisFormat format) {
        this.format = format;
    }

    @Override
    public ParticipationType getParticipationType() {
        return format.getParticipationType();
    }

    @Override
    public Integer getMaxTeamSize() {
        return format.getMaxTeamSize();
    }

    public Integer getBestOf() {
        return bestOf;
    }

    public void setBestOf(Integer bestOf) {
        this.bestOf = bestOf;
    }

    public Boolean getTiebreakFinalSet() {
        return tiebreakFinalSet;
    }

    public void setTiebreakFinalSet(Boolean tiebreakFinalSet) {
        this.tiebreakFinalSet = tiebreakFinalSet;
    }
}
