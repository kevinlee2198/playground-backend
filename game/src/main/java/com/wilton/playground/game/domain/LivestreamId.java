package com.wilton.playground.game.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

import java.io.Serializable;

@Embeddable
public class LivestreamId implements Serializable {
    @Column(name = "game_id")
    private long gameId;
    @Email
    @NotBlank
    @Column(name = "streamer")
    private String streamer;

    public LivestreamId() {
    }

    public LivestreamId(long gameId, String streamer) {
        this.gameId = gameId;
        this.streamer = streamer;
    }

    public long getGameId() {
        return gameId;
    }

    public void setGameId(long gameId) {
        this.gameId = gameId;
    }

    public String getStreamer() {
        return streamer;
    }

    public void setStreamer(String streamer) {
        this.streamer = streamer;
    }
}
