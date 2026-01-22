package com.wilton.playground.core.domain;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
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
import jakarta.persistence.UniqueConstraint;
import jakarta.validation.constraints.NotNull;
import java.util.Set;

// Entity for games that don't have teams - i.e. individual sports like marathons or 100m dash
@Entity
@Table(
        name = "individual_participant",
        uniqueConstraints =
                @UniqueConstraint(
                        name = "player_game_ux",
                        columnNames = {"game_id", "player_id"}))
public non-sealed class IndividualParticipant extends AbstractAuditingEntity<Long> implements GameParticipant {
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "individual_participant_seq_gen")
    @SequenceGenerator(
            name = "individual_participant_seq_gen",
            sequenceName = "individual_participant_seq",
            allocationSize = 50)
    @Column(name = "id")
    private Long id;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "game_id")
    private Game game;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "player_id")
    private Player player;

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

    public Player getPlayer() {
        return player;
    }

    public void setPlayer(Player player) {
        this.player = player;
    }

    public Set<Player> getPlayers() {
        return Set.of();
    }
}
