package com.wilton.playground.user.controller.dto;

import com.wilton.playground.user.domain.FriendshipStatus;
import java.time.Instant;

public class FriendshipGraphQLDto {
    private Long id;
    private UserGraphQLDto requester;
    private UserGraphQLDto addressee;
    private FriendshipStatus friendshipStatus;
    private Instant createdDate;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public UserGraphQLDto getRequester() {
        return requester;
    }

    public void setRequester(UserGraphQLDto requester) {
        this.requester = requester;
    }

    public UserGraphQLDto getAddressee() {
        return addressee;
    }

    public void setAddressee(UserGraphQLDto addressee) {
        this.addressee = addressee;
    }

    public FriendshipStatus getFriendshipStatus() {
        return friendshipStatus;
    }

    public void setFriendshipStatus(FriendshipStatus friendshipStatus) {
        this.friendshipStatus = friendshipStatus;
    }

    public Instant getCreatedDate() {
        return createdDate;
    }

    public void setCreatedDate(Instant createdDate) {
        this.createdDate = createdDate;
    }
}
