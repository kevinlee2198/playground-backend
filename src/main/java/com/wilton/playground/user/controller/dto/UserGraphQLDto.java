package com.wilton.playground.user.controller.dto;

public class UserGraphQLDto {
    private String id;
    private String username;
    private String firstName;
    private String lastName;
    private String displayName;
    private String biography;
    private FriendshipGraphQLDto friendshipGraphQLDto;

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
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

    public String getDisplayName() {
        return displayName;
    }

    public void setDisplayName(String displayName) {
        this.displayName = displayName;
    }

    public String getBiography() {
        return biography;
    }

    public void setBiography(String biography) {
        this.biography = biography;
    }

    public FriendshipGraphQLDto getFriendshipGraphQLDto() {
        return friendshipGraphQLDto;
    }

    public void setFriendshipGraphQLDto(FriendshipGraphQLDto friendshipGraphQLDto) {
        this.friendshipGraphQLDto = friendshipGraphQLDto;
    }
}
