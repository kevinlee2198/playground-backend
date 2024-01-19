package com.wilton.playground.api.graphql.game.dto;

import java.time.Instant;

//todo - convert to a record
public class SaveLivestreamInput {
    private Long gameId;
    private String url;
    private Instant startDate;

    public SaveLivestreamInput() {
    }

    public SaveLivestreamInput(Long gameId, String url, Instant startDate) {
        this.gameId = gameId;
        this.url = url;
        this.startDate = startDate;
    }

    public Long gameId() {
        return gameId;
    }

    public void setGameId(Long gameId) {
        this.gameId = gameId;
    }

    public String url() {
        return url;
    }

    public void setUrl(String url) {
        this.url = url;
    }

    public Instant startDate() {
        return startDate;
    }

    public void setStartDate(Instant startDate) {
        this.startDate = startDate;
    }
}
