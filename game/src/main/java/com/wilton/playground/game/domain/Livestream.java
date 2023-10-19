package com.wilton.playground.game.domain;

import com.wilton.playground.common.domain.AbstractTimestampAuditingEntity;
import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.MapsId;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.hibernate.validator.constraints.URL;

import java.time.Instant;

/**
 * Represents a livestream of a game
 * Unique key on streamer + gameId
 */
@Entity
@Table(name = "livestream")
public class Livestream extends AbstractTimestampAuditingEntity<LivestreamId> {
    @EmbeddedId
    private LivestreamId id;

    @NotBlank
    @URL
    @Column(name = "url")
    private String url;

    @Column(name = "start_date")
    private Instant startDate;

    @Column(name = "end_date")
    private Instant endDate;

    @NotNull
    @ManyToOne
    @MapsId("gameId")
    private Game game;

    @Override
    public LivestreamId getId() {
        return id;
    }

    public void setId(LivestreamId id) {
        this.id = id;
    }

    public String getUrl() {
        return url;
    }

    public void setUrl(String url) {
        this.url = url;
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

    public Game getGame() {
        return game;
    }

    public void setGame(Game game) {
        this.game = game;
    }
}
