package com.wilton.playground.core.domain;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import com.wilton.playground.common.domain.geo.Location;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.common.shared.SportType;
import jakarta.persistence.CascadeType;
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
import jakarta.persistence.OneToMany;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.Set;
import org.hibernate.annotations.DynamicUpdate;

/**
 * Table Containing Information about a game
 *
 * <p>{@code @DynamicUpdate}: an UPDATE sends only the changed columns, so a non-lifecycle write never
 * re-sends {@code game_status}.
 */
@Entity
@DynamicUpdate
@Table(
        name = "game",
        indexes = {
            @Index(name = "game_status_start_date_idx", columnList = "game_status, start_date"),
            @Index(name = "game_sport_start_date_idx", columnList = "sport_type, start_date")
        })
public class Game extends AbstractAuditingEntity<Long> {
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "game_seq_gen")
    @SequenceGenerator(name = "game_seq_gen", sequenceName = "game_seq", allocationSize = 50)
    @Column(name = "id")
    private Long id;

    @NotNull
    @Column(name = "start_date")
    private Instant startDate;

    @Column(name = "end_date")
    private Instant endDate;

    @NotNull
    @Column(name = "sport_type", updatable = false)
    @Enumerated(value = EnumType.STRING)
    private SportType sportType;

    @Column(name = "description")
    private String description;

    @NotNull
    @Column(name = "game_status")
    @Enumerated(value = EnumType.STRING)
    private GameStatus gameStatus = GameStatus.SCHEDULED;

    @NotNull
    @Column(name = "visibility")
    @Enumerated(value = EnumType.STRING)
    private GameVisibility visibility = GameVisibility.PUBLIC;

    @NotNull
    @Column(name = "stat_entry_mode")
    @Enumerated(value = EnumType.STRING)
    private StatEntryMode statEntryMode = StatEntryMode.OPEN;

    @Column(name = "league_id")
    private Long leagueId;

    @Column(name = "group_id")
    private Long groupId;

    @Column(name = "season_id")
    private Long seasonId;

    @Column(name = "source_series_id")
    private Long sourceSeriesId;

    @Column(name = "source_occurrence_date")
    private LocalDate sourceOccurrenceDate;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "location_id")
    private Location location;

    @OneToMany(mappedBy = "game", cascade = CascadeType.REMOVE, orphanRemoval = true)
    private Set<IndividualParticipant> individualParticipants = new HashSet<>();

    @OneToMany(mappedBy = "game", cascade = CascadeType.REMOVE, orphanRemoval = true)
    private Set<TeamInstance> teamInstances = new HashSet<>();

    @OneToMany(mappedBy = "game", cascade = CascadeType.REMOVE, orphanRemoval = true)
    private Set<GameMedia> gameMediaItems = new HashSet<>();

    @OneToMany(mappedBy = "game", cascade = CascadeType.REMOVE, orphanRemoval = true)
    private Set<GameMember> gameMembers = new HashSet<>();

    /**
     * Exists purely for JPA cascade delete semantics. Never eagerly fetch or navigate
     * in application code -- use GameInvitationRepository methods instead for all invitation queries.
     */
    @OneToMany(mappedBy = "game", cascade = CascadeType.REMOVE, orphanRemoval = true)
    private Set<GameInvitation> gameInvitations = new HashSet<>();

    public Game() {}

    public Game(Long id) {
        this.id = id;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Instant getStartDate() {
        return startDate;
    }

    public void setStartDate(Instant startDate) {
        this.startDate = startDate;
    }

    public Instant getEndDate() {
        return endDate;
    }

    public void setEndDate(Instant endDate) {
        this.endDate = endDate;
    }

    public Location getLocation() {
        return location;
    }

    public void setLocation(Location location) {
        this.location = location;
    }

    public Set<IndividualParticipant> getIndividualParticipants() {
        return individualParticipants;
    }

    public void setIndividualParticipants(Set<IndividualParticipant> individualParticipants) {
        this.individualParticipants = individualParticipants;
    }

    public Set<TeamInstance> getTeamInstances() {
        return teamInstances;
    }

    public void setTeamInstances(Set<TeamInstance> teamInstances) {
        this.teamInstances = teamInstances;
    }

    public void addTeamInstance(TeamInstance teamInstance) {
        this.teamInstances.add(teamInstance);
        teamInstance.setGame(this);
    }

    public void addTeamInstances(Set<TeamInstance> teamInstances) {
        teamInstances.forEach(this::addTeamInstance);
    }

    public SportType getSportType() {
        return sportType;
    }

    public void setSportType(SportType sportType) {
        this.sportType = sportType;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public GameStatus getGameStatus() {
        return gameStatus;
    }

    public void setGameStatus(GameStatus gameStatus) {
        this.gameStatus = gameStatus;
    }

    public Set<GameMedia> getGameMediaItems() {
        return gameMediaItems;
    }

    public void setGameMediaItems(Set<GameMedia> gameMediaItems) {
        this.gameMediaItems = gameMediaItems;
    }

    public GameVisibility getVisibility() {
        return visibility;
    }

    public void setVisibility(GameVisibility visibility) {
        this.visibility = visibility;
    }

    public boolean isFinalized() {
        return gameStatus == GameStatus.FINALIZED;
    }

    public StatEntryMode getStatEntryMode() {
        return statEntryMode;
    }

    public void setStatEntryMode(StatEntryMode statEntryMode) {
        this.statEntryMode = statEntryMode;
    }

    public Long getLeagueId() {
        return leagueId;
    }

    public void setLeagueId(Long leagueId) {
        this.leagueId = leagueId;
    }

    public Long getGroupId() {
        return groupId;
    }

    public void setGroupId(Long groupId) {
        this.groupId = groupId;
    }

    public Long getSeasonId() {
        return seasonId;
    }

    public void setSeasonId(Long seasonId) {
        this.seasonId = seasonId;
    }

    public Long getSourceSeriesId() {
        return sourceSeriesId;
    }

    public void setSourceSeriesId(Long sourceSeriesId) {
        this.sourceSeriesId = sourceSeriesId;
    }

    public LocalDate getSourceOccurrenceDate() {
        return sourceOccurrenceDate;
    }

    public void setSourceOccurrenceDate(LocalDate sourceOccurrenceDate) {
        this.sourceOccurrenceDate = sourceOccurrenceDate;
    }

    public Set<GameMember> getGameMembers() {
        return gameMembers;
    }

    public void setGameMembers(Set<GameMember> gameMembers) {
        this.gameMembers = gameMembers;
    }

    public Set<GameInvitation> getGameInvitations() {
        return gameInvitations;
    }

    public void setGameInvitations(Set<GameInvitation> gameInvitations) {
        this.gameInvitations = gameInvitations;
    }
}
