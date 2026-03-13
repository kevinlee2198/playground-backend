package com.wilton.playground.user.controller.dto;

public class UpdateUserResponseGraphQLDto {
    private CurrentUserGraphQLDto user;

    public CurrentUserGraphQLDto getUser() {
        return user;
    }

    public void setUser(CurrentUserGraphQLDto user) {
        this.user = user;
    }
}
