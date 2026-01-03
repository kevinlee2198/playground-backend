package com.wilton.playground.user.controller.dto;

public class DeclineFriendRequestResponseGraphQLDto {
    private FriendshipGraphQLDto friendship;

    public FriendshipGraphQLDto getFriendship() {
        return friendship;
    }

    public void setFriendship(FriendshipGraphQLDto friendship) {
        this.friendship = friendship;
    }
}
