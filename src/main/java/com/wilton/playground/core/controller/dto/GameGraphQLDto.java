package com.wilton.playground.core.controller.dto;

import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.common.util.TimeZones;
import com.wilton.playground.core.domain.GameBelongsTo;
import com.wilton.playground.core.domain.GameKind;
import com.wilton.playground.core.domain.GameOrigin;
import com.wilton.playground.core.domain.ParticipationType;
import com.wilton.playground.core.domain.StatEntryMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;

public class GameGraphQLDto {
    private Long id;
    private String description;
    private Instant startDate;
    private Instant endDate;
    private Instant startedAt;
    private Instant endedAt;
    private String timeZone;
    private SportType sportType;
    private ParticipationType participationType;
    private GameStatus gameStatus;
    private String cancelNote;
    private GameVisibility visibility;
    private StatEntryMode statEntryMode;
    private Integer places;
    private Double distance;
    private Long leagueId;
    private Long seasonId;
    private GameKind kind;
    private Long groupId;
    private Long sourceSeriesId;
    private GameOrigin origin;
    private LocalDate startDay;
    private GameRecordingGraphQLDto recording;
    private String shareToken;
    private long revision;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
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

    public LocalDateTime getLocalStart() {
        return TimeZones.clockTimeOf(startDate, timeZone);
    }

    public SportType getSportType() {
        return sportType;
    }

    public void setSportType(SportType sportType) {
        this.sportType = sportType;
    }

    public ParticipationType getParticipationType() {
        return participationType;
    }

    public void setParticipationType(ParticipationType participationType) {
        this.participationType = participationType;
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

    public void setCancelNote(String cancelNote) {
        this.cancelNote = cancelNote;
    }

    public GameVisibility getVisibility() {
        return visibility;
    }

    public void setVisibility(GameVisibility visibility) {
        this.visibility = visibility;
    }

    public StatEntryMode getStatEntryMode() {
        return statEntryMode;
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

    public Double getDistance() {
        return distance;
    }

    public void setDistance(Double distance) {
        this.distance = distance;
    }

    public Long getLeagueId() {
        return leagueId;
    }

    public void setLeagueId(Long leagueId) {
        this.leagueId = leagueId;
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

    public Long getGroupId() {
        return groupId;
    }

    public void setGroupId(Long groupId) {
        this.groupId = groupId;
    }

    public GameBelongsTo getBelongsTo() {
        if (seasonId != null) {
            return GameBelongsTo.SEASON;
        }
        if (groupId != null) {
            return GameBelongsTo.GROUP;
        }
        return GameBelongsTo.NOTHING;
    }

    public Long getSourceSeriesId() {
        return sourceSeriesId;
    }

    public void setSourceSeriesId(Long sourceSeriesId) {
        this.sourceSeriesId = sourceSeriesId;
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

    public GameRecordingGraphQLDto getRecording() {
        return recording;
    }

    public void setRecording(GameRecordingGraphQLDto recording) {
        this.recording = recording;
    }

    public String getShareToken() {
        return shareToken;
    }

    public void setShareToken(String shareToken) {
        this.shareToken = shareToken;
    }

    public boolean isPlannedForTheLink() {
        return origin == GameOrigin.PLANNED && visibility == GameVisibility.LINK;
    }

    public boolean isLoggedInASeason() {
        return origin == GameOrigin.LOGGED && seasonId != null;
    }

    public long getRevision() {
        return revision;
    }

    public void setRevision(long revision) {
        this.revision = revision;
    }
}
