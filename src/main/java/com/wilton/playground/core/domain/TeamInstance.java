package com.wilton.playground.core.domain;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import com.wilton.playground.user.domain.PlaygroundUser;
import jakarta.persistence.Column;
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
import jakarta.validation.constraints.NotNull;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

@Entity
@Table(
        name = "team_instance",
        indexes = {@Index(name = "team_instance_game_name_id_idx", columnList = "game_id, name, id")})
public class TeamInstance extends AbstractAuditingEntity<Long> {
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "team_instance_seq_gen")
    @SequenceGenerator(name = "team_instance_seq_gen", sequenceName = "team_instance_seq", allocationSize = 50)
    @Column(name = "id")
    private Long id;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "game_id")
    private Game game;

    @NotNull
    @Column(name = "side_number", updatable = false)
    private Integer sideNumber;

    @Column(name = "name")
    private String name;

    @Column(name = "description")
    private String description;

    @Column(name = "source_team_id")
    private Long sourceTeamId;

    @Column(name = "color")
    private String color;

    @Column(name = "request_id", updatable = false)
    private UUID requestId;

    @ManyToMany
    @JoinTable(
            name = "team_instance_members",
            joinColumns = @JoinColumn(name = "team_instance_id"),
            inverseJoinColumns = @JoinColumn(name = "user_id"))
    private Set<PlaygroundUser> roster = new HashSet<>();

    @ManyToMany
    @JoinTable(
            name = "team_instance_guests",
            joinColumns = @JoinColumn(name = "team_instance_id"),
            inverseJoinColumns = @JoinColumn(name = "guest_participant_id"))
    private Set<GuestParticipant> guests = new HashSet<>();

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

    public Integer getSideNumber() {
        return sideNumber;
    }

    public void setSideNumber(Integer sideNumber) {
        this.sideNumber = sideNumber;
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

    public Long getSourceTeamId() {
        return sourceTeamId;
    }

    public void setSourceTeamId(Long sourceTeamId) {
        this.sourceTeamId = sourceTeamId;
    }

    public String getColor() {
        return color;
    }

    public void setColor(String color) {
        this.color = color;
    }

    public UUID getRequestId() {
        return requestId;
    }

    public void setRequestId(UUID requestId) {
        this.requestId = requestId;
    }

    public Set<PlaygroundUser> getRoster() {
        return roster;
    }

    public void setRoster(Set<PlaygroundUser> roster) {
        this.roster = roster;
    }

    public Set<GuestParticipant> getGuests() {
        return guests;
    }

    public void setGuests(Set<GuestParticipant> guests) {
        this.guests = guests;
    }
}
