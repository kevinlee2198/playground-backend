package com.wilton.playground.user.controller.dto;

public class CurrentUserGraphQLDto extends PlaygroundUserGraphQLDto {
    private String email;

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }
}
