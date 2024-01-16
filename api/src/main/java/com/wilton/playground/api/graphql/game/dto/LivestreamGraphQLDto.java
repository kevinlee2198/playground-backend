package com.wilton.playground.api.graphql.game.dto;

import java.net.URI;
import java.time.Instant;

public class LivestreamGraphQLDto {
    private String streamer;
    private Long gameId;
    private URI url;
    private Instant startDate;
    private Instant endDate;

    public LivestreamGraphQLDto() {}

    public LivestreamGraphQLDto(String streamer, Long gameId, URI url, Instant startDate, Instant endDate) {
        this.streamer = streamer;
        this.gameId = gameId;
        this.url = url;
        this.startDate = startDate;
        this.endDate = endDate;
    }

    public String getStreamer() {
        return streamer;
    }

    public void setStreamer(String streamer) {
        this.streamer = streamer;
    }

    public Long getGameId() {
        return gameId;
    }

    public void setGameId(Long gameId) {
        this.gameId = gameId;
    }

    public URI getUrl() {
        return url;
    }

    public void setUrl(URI url) {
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
}
