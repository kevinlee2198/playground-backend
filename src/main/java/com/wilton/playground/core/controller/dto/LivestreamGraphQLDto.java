package com.wilton.playground.core.controller.dto;

import com.wilton.playground.common.api.HasUserGraphQLDto;
import com.wilton.playground.common.core.LivestreamProvider;
import com.wilton.playground.common.core.LivestreamStatus;
import java.net.URI;

public class LivestreamGraphQLDto implements HasUserGraphQLDto {
    private Long id;
    private Long gameId;
    private String userId;
    private LivestreamProvider provider;
    private String title;
    private String description;
    private URI streamUrl;
    private LivestreamStatus status;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getGameId() {
        return gameId;
    }

    public void setGameId(Long gameId) {
        this.gameId = gameId;
    }

    public String getUserId() {
        return userId;
    }

    public void setUserId(String userId) {
        this.userId = userId;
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

    public LivestreamStatus getStatus() {
        return status;
    }

    public void setStatus(LivestreamStatus status) {
        this.status = status;
    }
}
