package com.wilton.playground.user.controller.dto;

public class PlaygroundUserGraphQLDto {
    private String id;
    private String firstName;
    private String lastName;
    private FriendshipGraphQLDto friendshipGraphQLDto;

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getFirstName() {
        return firstName;
    }

    public void setFirstName(String firstName) {
        this.firstName = firstName;
    }

    public String getLastName() {
        return lastName;
    }

    public void setLastName(String lastName) {
        this.lastName = lastName;
    }

    public FriendshipGraphQLDto getFriendshipGraphQLDto() {
        return friendshipGraphQLDto;
    }

    public void setFriendshipGraphQLDto(FriendshipGraphQLDto friendshipGraphQLDto) {
        this.friendshipGraphQLDto = friendshipGraphQLDto;
    }
}
