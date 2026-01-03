package com.wilton.playground.core.service.dto;

import com.wilton.playground.common.core.LivestreamProvider;
import java.net.URI;

public class StartLivestreamRequest {
    private Long gameId;
    private LivestreamProvider provider;
    private String title;
    private String description;
    private URI streamUrl;

    public Long getGameId() {
        return gameId;
    }

    public void setGameId(Long gameId) {
        this.gameId = gameId;
    }

    public LivestreamProvider getProvider() {
        return provider;
    }

    public void setProvider(LivestreamProvider provider) {
        this.provider = provider;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public URI getStreamUrl() {
        return streamUrl;
    }

    public void setStreamUrl(URI streamUrl) {
        this.streamUrl = streamUrl;
    }
}
