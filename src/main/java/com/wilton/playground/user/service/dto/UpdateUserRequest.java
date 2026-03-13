package com.wilton.playground.user.service.dto;

import org.springframework.graphql.data.ArgumentValue;

public class UpdateUserRequest {
    private ArgumentValue<String> biography = ArgumentValue.omitted();
    private ArgumentValue<String> displayName = ArgumentValue.omitted();

    public ArgumentValue<String> getBiography() {
        return biography;
    }

    public void setBiography(ArgumentValue<String> biography) {
        this.biography = biography;
    }

    public ArgumentValue<String> getDisplayName() {
        return displayName;
    }

    public void setDisplayName(ArgumentValue<String> displayName) {
        this.displayName = displayName;
    }
}
