package com.wilton.playground.user.service.dto;

import com.wilton.playground.user.domain.ProfileVisibility;
import org.springframework.graphql.data.ArgumentValue;

public class UpdateUserPreferencesRequest {
    private ArgumentValue<ProfileVisibility> profileVisibility = ArgumentValue.omitted();
    private ArgumentValue<Boolean> showGameHistory = ArgumentValue.omitted();

    public ArgumentValue<ProfileVisibility> getProfileVisibility() {
        return profileVisibility;
    }

    public void setProfileVisibility(ArgumentValue<ProfileVisibility> profileVisibility) {
        this.profileVisibility = profileVisibility;
    }

    public ArgumentValue<Boolean> getShowGameHistory() {
        return showGameHistory;
    }

    public void setShowGameHistory(ArgumentValue<Boolean> showGameHistory) {
        this.showGameHistory = showGameHistory;
    }
}
