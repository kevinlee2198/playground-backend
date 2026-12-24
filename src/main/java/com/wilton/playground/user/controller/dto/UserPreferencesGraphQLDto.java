package com.wilton.playground.user.controller.dto;

import com.wilton.playground.user.domain.ProfileVisibility;

public class UserPreferencesGraphQLDto {
    private Long id;
    private ProfileVisibility profileVisibility;
    private Boolean showGameHistory;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public ProfileVisibility getProfileVisibility() {
        return profileVisibility;
    }

    public void setProfileVisibility(ProfileVisibility profileVisibility) {
        this.profileVisibility = profileVisibility;
    }

    public Boolean getShowGameHistory() {
        return showGameHistory;
    }

    public void setShowGameHistory(Boolean showGameHistory) {
        this.showGameHistory = showGameHistory;
    }
}
