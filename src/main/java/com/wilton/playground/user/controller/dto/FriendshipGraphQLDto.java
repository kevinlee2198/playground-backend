package com.wilton.playground.user.controller.dto;

import com.wilton.playground.user.domain.FriendshipStatus;

public class FriendshipGraphQLDto {
    private String requesterId;
    private String addresseeId;
    private FriendshipStatus friendshipStatus;

    public String getRequesterId() {
        return requesterId;
    }

    public void setRequesterId(String requesterId) {
        this.requesterId = requesterId;
    }

    public String getAddresseeId() {
        return addresseeId;
    }

    public void setAddresseeId(String addresseeId) {
        this.addresseeId = addresseeId;
    }

    public FriendshipStatus getFriendshipStatus() {
        return friendshipStatus;
    }

    public void setFriendshipStatus(FriendshipStatus friendshipStatus) {
        this.friendshipStatus = friendshipStatus;
    }
}
