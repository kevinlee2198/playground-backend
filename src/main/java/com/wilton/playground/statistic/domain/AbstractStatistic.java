package com.wilton.playground.statistic.domain;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import com.wilton.playground.common.shared.PlayerStats;
import com.wilton.playground.core.domain.GameAthlete;
import jakarta.persistence.Column;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Version;
import jakarta.validation.constraints.NotNull;

@MappedSuperclass
public abstract class AbstractStatistic extends AbstractAuditingEntity<Long> implements PlayerStats {
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "statistic_seq_gen")
    @Column(name = "id")
    private Long id;

    @OneToOne(fetch = FetchType.LAZY)
    @NotNull
    @JoinColumn(name = "athlete_id", updatable = false)
    private GameAthlete athlete;

    @Version
    @Column(name = "version")
    private Long version;

    public void recalculate() {}

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public GameAthlete getAthlete() {
        return athlete;
    }

    public void setAthlete(GameAthlete athlete) {
        this.athlete = athlete;
    }

    @Override
    public Long getUserId() {
        return athlete.getPerson().getUserId();
    }

    public Long getGameId() {
        return athlete.getGame().getId();
    }

    public Long getVersion() {
        return version;
    }
}
