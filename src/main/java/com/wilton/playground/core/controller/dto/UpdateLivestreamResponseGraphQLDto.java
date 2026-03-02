package com.wilton.playground.core.controller.dto;

public class UpdateLivestreamResponseGraphQLDto {
    private LivestreamGraphQLDto livestream;

    public LivestreamGraphQLDto getLivestream() {
        return livestream;
    }

    public void setLivestream(LivestreamGraphQLDto livestream) {
        this.livestream = livestream;
    }
}
