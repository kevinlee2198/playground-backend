package com.wilton.playground.league.competition.domain;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import com.wilton.playground.league.competition.service.dto.LeagueGameDefaults;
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
import java.time.LocalDate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "season")
public class Season extends AbstractAuditingEntity<Long> {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "season_seq_gen")
    @SequenceGenerator(name = "season_seq_gen", sequenceName = "season_seq", allocationSize = 50)
    @Column(name = "id")
    private Long id;

    @NotNull
    @Column(name = "league_id")
    private Long leagueId;

    @NotNull
    @Column(name = "name")
    private String name;

    @NotNull
    @Column(name = "status")
    @Enumerated(EnumType.STRING)
    private SeasonStatus status = SeasonStatus.ACTIVE;

    @Column(name = "start_date")
    private LocalDate startDate;

    @Column(name = "end_date")
    private LocalDate endDate;

    /**
     * Per-Season override of {@code League.gameDefaults}. Reserved field — no service writes
     * this PR; ships now to avoid a follow-up Flyway bump when the override path activates.
     * Same JSONB / SNAKE_CASE caveats as {@code League.gameDefaults}.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "game_defaults_override", columnDefinition = "jsonb")
    private LeagueGameDefaults gameDefaultsOverride;

    @Version
    @Column(name = "version")
    private Long version;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getLeagueId() {
        return leagueId;
    }

    public void setLeagueId(Long leagueId) {
        this.leagueId = leagueId;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public SeasonStatus getStatus() {
        return status;
    }

    public void setStatus(SeasonStatus status) {
        this.status = status;
    }

    public LocalDate getStartDate() {
        return startDate;
    }

    public void setStartDate(LocalDate startDate) {
        this.startDate = startDate;
    }

    public LocalDate getEndDate() {
        return endDate;
    }

    public void setEndDate(LocalDate endDate) {
        this.endDate = endDate;
    }

    public LeagueGameDefaults getGameDefaultsOverride() {
        return gameDefaultsOverride;
    }

    public void setGameDefaultsOverride(LeagueGameDefaults gameDefaultsOverride) {
        this.gameDefaultsOverride = gameDefaultsOverride;
    }

    public Long getVersion() {
        return version;
    }

    public void setVersion(Long version) {
        this.version = version;
    }
}
