package com.wilton.playground.core.domain;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import com.wilton.playground.common.domain.EntityAttributeConverter;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Represents an instance of a team that played in a game
 * Essentially a snapshot of a team for a game
 */
@Entity
@Table(
        name = "team_instance",
        indexes = {@Index(name = "team_instance_game_name_id_idx", columnList = "game_id, name, id")})
public non-sealed class TeamInstance extends AbstractAuditingEntity<Long> implements GameParticipant {
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "team_instance_seq_gen")
    @SequenceGenerator(name = "team_instance_seq_gen", sequenceName = "team_instance_seq", allocationSize = 50)
    @Column(name = "id")
    private Long id;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "game_id")
    private Game game;

    @NotBlank
    @Column(name = "name")
    private String name;

    @Column(name = "description")
    private String description;

    @ManyToMany
    @JoinTable(
            name = "team_player",
            joinColumns = @JoinColumn(name = "team_id"),
            inverseJoinColumns = @JoinColumn(name = "player_id"))
    private Set<Player> players = new HashSet<>();

    @Convert(converter = EntityAttributeConverter.class)
    private Map<String, Object> attributes;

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

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public Set<Player> getPlayers() {
        return players;
    }

    public void setPlayers(Set<Player> players) {
        this.players = players;
    }

    public void addPlayers(Set<Player> players) {
        this.players.addAll(players);
    }

    public void addPlayer(Player player) {
        this.players.add(player);
    }

    public Map<String, Object> getAttributes() {
        return attributes;
    }

    public void setAttributes(Map<String, Object> attributes) {
        this.attributes = attributes;
    }
}
