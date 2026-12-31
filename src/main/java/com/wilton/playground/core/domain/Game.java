package com.wilton.playground.core.domain;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.common.shared.GameLifecycleEvent;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.security.ShareTokens;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.OneToMany;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.Formula;
import org.springframework.util.StringUtils;

/**
 * Table Containing Information about a game
 *
 * <p>{@code @DynamicUpdate}: an UPDATE sends only the changed columns, so a non-lifecycle write never
 * re-sends {@code game_status}.
 */
@Entity
@DynamicUpdate
@Table(name = "game", indexes = @Index(name = "game_status_start_date_idx", columnList = "game_status, start_date"))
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

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "ended_at")
    private Instant endedAt;

    @NotNull
    @Column(name = "time_zone")
    private String timeZone;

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

    @Column(name = "cancel_note")
    private String cancelNote;

    @NotNull
    @Column(name = "visibility")
    @Enumerated(value = EnumType.STRING)
    private GameVisibility visibility = GameVisibility.PUBLIC;

    @Formula(GameAudience.FORMULA)
    @Enumerated(value = EnumType.STRING)
    private GameVisibility audience;

    @Formula(GameAudience.CLOSED_FORMULA)
    private boolean closedByItsLeague;

    @Column(name = "stat_entry_mode")
    @Enumerated(value = EnumType.STRING)
    private StatEntryMode statEntryMode = StatEntryMode.OPEN;

    @Formula("(select l.stat_entry_mode from season s join league l on l.id = s.league_id where s.id = season_id)")
    @Enumerated(value = EnumType.STRING)
    private StatEntryMode leagueStatEntryMode;

    @Column(name = "places")
    private Integer places;

    @Formula("(select s.league_id from season s where s.id = season_id)")
    private Long leagueId;

    @Column(name = "group_id")
    private Long groupId;

    @Column(name = "season_id")
    private Long seasonId;

    @Column(name = "kind")
    @Enumerated(value = EnumType.STRING)
    private GameKind kind;

    @Column(name = "source_series_id")
    private Long sourceSeriesId;

    @Column(name = "source_occurrence_date")
    private LocalDate sourceOccurrenceDate;

    @NotNull
    @Column(name = "origin", updatable = false)
    @Enumerated(value = EnumType.STRING)
    private GameOrigin origin = GameOrigin.PLANNED;

    @Column(name = "start_day")
    private LocalDate startDay;

    @Column(name = "result_recorded_at")
    private Instant resultRecordedAt;

    @Column(name = "result_recorded_by_id")
    private Long resultRecordedById;

    @Column(name = "record_request_id")
    private UUID recordRequestId;

    @Column(name = "create_request_id", updatable = false)
    private UUID createRequestId;

    @Column(name = "share_token")
    private String shareToken;

    @Formula("coalesce((select r.revision from game_revision r where r.game_id = id), 0)")
    private long revision;

    @Embedded
    private Place place;

    @OneToMany(mappedBy = "game", cascade = CascadeType.REMOVE, orphanRemoval = true)
    private Set<GameSide> sides = new HashSet<>();

    @OneToMany(mappedBy = "game", cascade = CascadeType.REMOVE, orphanRemoval = true)
    private Set<GameMedia> gameMediaItems = new HashSet<>();

    @OneToMany(mappedBy = "game", cascade = CascadeType.REMOVE, orphanRemoval = true)
    private Set<GameMember> gameMembers = new HashSet<>();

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

    public Instant getStartedAt() {
        return startedAt;
    }

    public void setStartedAt(Instant startedAt) {
        this.startedAt = startedAt;
    }

    public Instant getEndedAt() {
        return endedAt;
    }

    public void setEndedAt(Instant endedAt) {
        this.endedAt = endedAt;
    }

    public String getTimeZone() {
        return timeZone;
    }

    public void setTimeZone(String timeZone) {
        this.timeZone = timeZone;
    }

    public Place getPlace() {
        return place;
    }

    public void setPlace(Place place) {
        this.place = place;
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

    public String getCancelNote() {
        return cancelNote;
    }

    public void cancel(String note) {
        gameStatus = gameStatus.next(GameLifecycleEvent.CANCEL);
        cancelNote = StringUtils.hasText(note) ? note.strip() : null;
    }

    public void resume() {
        gameStatus = gameStatus.next(GameLifecycleEvent.RESUME);
        cancelNote = null;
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
        if (visibility != this.visibility) {
            shareToken = visibility == GameVisibility.LINK ? ShareTokens.newToken() : null;
        }
        this.visibility = visibility;
    }

    /**
     * Hibernate reads a formula only with the game's own select: this is null on a game that was just made, and after
     * {@link #setVisibility} or {@link #setSeasonId} it is right only once the game was flushed and refreshed.
     */
    public GameVisibility getAudience() {
        return audience;
    }

    public boolean isClosedByItsLeague() {
        return closedByItsLeague;
    }

    public boolean isFinalized() {
        return gameStatus == GameStatus.FINALIZED;
    }

    public StatEntryMode getStatEntryMode() {
        return seasonId == null ? statEntryMode : leagueStatEntryMode;
    }

    public void setStatEntryMode(StatEntryMode statEntryMode) {
        this.statEntryMode = statEntryMode;
    }

    public Integer getPlaces() {
        return places;
    }

    public void setPlaces(Integer places) {
        this.places = places;
    }

    /**
     * The league of the game's season, read by a formula in the game's own select: after {@link #setSeasonId} it is
     * right once the game was flushed and refreshed.
     */
    public Long getLeagueId() {
        return leagueId;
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

    public GameKind getKind() {
        return kind;
    }

    public void setKind(GameKind kind) {
        this.kind = kind;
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

    public GameOrigin getOrigin() {
        return origin;
    }

    public void setOrigin(GameOrigin origin) {
        this.origin = origin;
    }

    public LocalDate getStartDay() {
        return startDay;
    }

    public void setStartDay(LocalDate startDay) {
        this.startDay = startDay;
    }

    public Instant getResultRecordedAt() {
        return resultRecordedAt;
    }

    public void setResultRecordedAt(Instant resultRecordedAt) {
        this.resultRecordedAt = resultRecordedAt;
    }

    public boolean isRecorded() {
        return resultRecordedAt != null;
    }

    public Long getResultRecordedById() {
        return resultRecordedById;
    }

    public void setResultRecordedById(Long resultRecordedById) {
        this.resultRecordedById = resultRecordedById;
    }

    public UUID getRecordRequestId() {
        return recordRequestId;
    }

    public void setRecordRequestId(UUID recordRequestId) {
        this.recordRequestId = recordRequestId;
    }

    public UUID getCreateRequestId() {
        return createRequestId;
    }

    public void setCreateRequestId(UUID createRequestId) {
        this.createRequestId = createRequestId;
    }

    public String getShareToken() {
        return shareToken;
    }

    /**
     * Read by a formula in the game's own select; a query that limits its rows, fetches a collection and also fetches a
     * game fails in Hibernate 7.4 because of it (invalid SQL), so drop the limit or fetch the collection separately.
     */
    public long getRevision() {
        return revision;
    }

    public void setRevision(long revision) {
        this.revision = revision;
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
