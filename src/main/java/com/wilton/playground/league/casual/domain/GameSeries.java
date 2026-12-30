package com.wilton.playground.league.casual.domain;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.service.dto.sport.GameMetadataRequest;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.sql.Types;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "game_series")
public class GameSeries extends AbstractAuditingEntity<Long> {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "game_series_seq_gen")
    @SequenceGenerator(name = "game_series_seq_gen", sequenceName = "game_series_seq", allocationSize = 50)
    @Column(name = "id")
    private Long id;

    @NotNull
    @Column(name = "group_id")
    private Long groupId;

    @Column(name = "name")
    private String name;

    @NotNull
    @Column(name = "every_weeks")
    private Integer everyWeeks;

    @NotEmpty
    @JdbcTypeCode(Types.ARRAY)
    @Enumerated(EnumType.STRING)
    @Column(name = "days", columnDefinition = "TEXT[]")
    private DayOfWeek[] days;

    @NotNull
    @Column(name = "first_day")
    private LocalDate firstDay;

    @Column(name = "last_day")
    private LocalDate lastDay;

    @NotNull
    @Column(name = "start_time")
    private LocalTime startTime;

    @NotNull
    @Column(name = "duration_minutes")
    private Integer durationMinutes;

    @Column(name = "places")
    private Integer places;

    @Column(name = "time_zone")
    private String timeZone;

    @Embedded
    private Place place;

    @NotNull
    @Column(name = "sport_type")
    @Enumerated(EnumType.STRING)
    private SportType sportType;

    @NotNull
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "game_defaults", columnDefinition = "jsonb")
    private GameMetadataRequest gameDefaults;

    @NotNull
    @JdbcTypeCode(Types.ARRAY)
    @Column(name = "skip_dates", columnDefinition = "DATE[]")
    private LocalDate[] skipDates = new LocalDate[0];

    @NotNull
    @Column(name = "request_id")
    private UUID requestId;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getGroupId() {
        return groupId;
    }

    public void setGroupId(Long groupId) {
        this.groupId = groupId;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public Integer getEveryWeeks() {
        return everyWeeks;
    }

    public void setEveryWeeks(Integer everyWeeks) {
        this.everyWeeks = everyWeeks;
    }

    public DayOfWeek[] getDays() {
        return days;
    }

    public void setDays(DayOfWeek[] days) {
        this.days = days;
    }

    public LocalDate getFirstDay() {
        return firstDay;
    }

    public void setFirstDay(LocalDate firstDay) {
        this.firstDay = firstDay;
    }

    public LocalDate getLastDay() {
        return lastDay;
    }

    public void setLastDay(LocalDate lastDay) {
        this.lastDay = lastDay;
    }

    public LocalTime getStartTime() {
        return startTime;
    }

    public void setStartTime(LocalTime startTime) {
        this.startTime = startTime;
    }

    public Integer getDurationMinutes() {
        return durationMinutes;
    }

    public void setDurationMinutes(Integer durationMinutes) {
        this.durationMinutes = durationMinutes;
    }

    public Integer getPlaces() {
        return places;
    }

    public void setPlaces(Integer places) {
        this.places = places;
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

    public GameMetadataRequest getGameDefaults() {
        return gameDefaults;
    }

    public void setGameDefaults(GameMetadataRequest gameDefaults) {
        this.gameDefaults = gameDefaults;
    }

    public LocalDate[] getSkipDates() {
        return skipDates;
    }

    public void setSkipDates(LocalDate[] skipDates) {
        this.skipDates = skipDates;
    }

    public boolean isSkipped(LocalDate date) {
        return Arrays.asList(skipDates).contains(date);
    }

    public UUID getRequestId() {
        return requestId;
    }

    public void setRequestId(UUID requestId) {
        this.requestId = requestId;
    }
}
