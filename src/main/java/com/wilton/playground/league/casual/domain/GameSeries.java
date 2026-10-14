package com.wilton.playground.league.casual.domain;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.league.shared.service.dto.GameDefaults;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import jakarta.validation.constraints.NotNull;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.locationtech.jts.geom.Point;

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
    @Column(name = "rrule")
    private String rrule;

    @NotNull
    @Column(name = "dtstart")
    private Instant dtstart;

    @NotNull
    @Column(name = "duration_minutes")
    private Integer durationMinutes;

    @Column(name = "location_name")
    private String locationName;

    @Column(name = "location_geo", columnDefinition = "geography(Point, 4326)")
    private Point locationGeo;

    @NotNull
    @Column(name = "sport_type")
    @Enumerated(EnumType.STRING)
    private SportType sportType;

    /**
     * Sport-format defaults snapshotted onto every Game materialized from this series (mirrors
     * {@code League.gameDefaults}). Required at create time — core's {@code createGameMetadata}
     * demands per-sport metadata, so a series cannot exist without defaults. Stored as JSONB;
     * property names within the blob are snake_case per the shared ObjectMapper.
     */
    @NotNull
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "game_defaults", columnDefinition = "jsonb")
    private GameDefaults gameDefaults;

    @NotNull
    @JdbcTypeCode(Types.ARRAY)
    @Column(name = "skip_dates", columnDefinition = "DATE[]")
    private LocalDate[] skipDates = new LocalDate[0];

    @Column(name = "max_participants")
    private Integer maxParticipants;

    @NotNull
    @Column(name = "status")
    @Enumerated(EnumType.STRING)
    private GameSeriesStatus status = GameSeriesStatus.ACTIVE;

    @Version
    @Column(name = "version")
    private Long version;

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

    public String getRrule() {
        return rrule;
    }

    public void setRrule(String rrule) {
        this.rrule = rrule;
    }

    public Instant getDtstart() {
        return dtstart;
    }

    public void setDtstart(Instant dtstart) {
        this.dtstart = dtstart;
    }

    public Integer getDurationMinutes() {
        return durationMinutes;
    }

    public void setDurationMinutes(Integer durationMinutes) {
        this.durationMinutes = durationMinutes;
    }

    public String getLocationName() {
        return locationName;
    }

    public void setLocationName(String locationName) {
        this.locationName = locationName;
    }

    public Point getLocationGeo() {
        return locationGeo;
    }

    public void setLocationGeo(Point locationGeo) {
        this.locationGeo = locationGeo;
    }

    public SportType getSportType() {
        return sportType;
    }

    public void setSportType(SportType sportType) {
        this.sportType = sportType;
    }

    public GameDefaults getGameDefaults() {
        return gameDefaults;
    }

    public void setGameDefaults(GameDefaults gameDefaults) {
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

    public Integer getMaxParticipants() {
        return maxParticipants;
    }

    public void setMaxParticipants(Integer maxParticipants) {
        this.maxParticipants = maxParticipants;
    }

    public GameSeriesStatus getStatus() {
        return status;
    }

    public void setStatus(GameSeriesStatus status) {
        this.status = status;
    }

    public Long getVersion() {
        return version;
    }

    public void setVersion(Long version) {
        this.version = version;
    }
}
