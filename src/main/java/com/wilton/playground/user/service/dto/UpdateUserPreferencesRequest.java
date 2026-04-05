package com.wilton.playground.user.service.dto;

import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.user.domain.EmailDigestFrequency;
import com.wilton.playground.user.domain.MeasurementUnit;
import com.wilton.playground.user.domain.ProfileVisibility;
import java.util.Set;
import org.springframework.graphql.data.ArgumentValue;

public class UpdateUserPreferencesRequest {
    private ArgumentValue<MeasurementUnit> measurementUnit = ArgumentValue.omitted();
    private ArgumentValue<Boolean> notificationsEnabled = ArgumentValue.omitted();
    private ArgumentValue<EmailDigestFrequency> emailDigestFrequency = ArgumentValue.omitted();
    private ArgumentValue<ProfileVisibility> profileVisibility = ArgumentValue.omitted();
    private ArgumentValue<Boolean> showOnlineStatus = ArgumentValue.omitted();
    private ArgumentValue<Boolean> showGameHistory = ArgumentValue.omitted();
    private ArgumentValue<Boolean> showStatistics = ArgumentValue.omitted();
    private ArgumentValue<Set<SportType>> preferredSports = ArgumentValue.omitted();

    public ArgumentValue<MeasurementUnit> getMeasurementUnit() {
        return measurementUnit;
    }

    public void setMeasurementUnit(ArgumentValue<MeasurementUnit> measurementUnit) {
        this.measurementUnit = measurementUnit;
    }

    public ArgumentValue<Boolean> getNotificationsEnabled() {
        return notificationsEnabled;
    }

    public void setNotificationsEnabled(ArgumentValue<Boolean> notificationsEnabled) {
        this.notificationsEnabled = notificationsEnabled;
    }

    public ArgumentValue<EmailDigestFrequency> getEmailDigestFrequency() {
        return emailDigestFrequency;
    }

    public void setEmailDigestFrequency(ArgumentValue<EmailDigestFrequency> emailDigestFrequency) {
        this.emailDigestFrequency = emailDigestFrequency;
    }

    public ArgumentValue<ProfileVisibility> getProfileVisibility() {
        return profileVisibility;
    }

    public void setProfileVisibility(ArgumentValue<ProfileVisibility> profileVisibility) {
        this.profileVisibility = profileVisibility;
    }

    public ArgumentValue<Boolean> getShowOnlineStatus() {
        return showOnlineStatus;
    }

    public void setShowOnlineStatus(ArgumentValue<Boolean> showOnlineStatus) {
        this.showOnlineStatus = showOnlineStatus;
    }

    public ArgumentValue<Boolean> getShowGameHistory() {
        return showGameHistory;
    }

    public void setShowGameHistory(ArgumentValue<Boolean> showGameHistory) {
        this.showGameHistory = showGameHistory;
    }

    public ArgumentValue<Boolean> getShowStatistics() {
        return showStatistics;
    }

    public void setShowStatistics(ArgumentValue<Boolean> showStatistics) {
        this.showStatistics = showStatistics;
    }

    public ArgumentValue<Set<SportType>> getPreferredSports() {
        return preferredSports;
    }

    public void setPreferredSports(ArgumentValue<Set<SportType>> preferredSports) {
        this.preferredSports = preferredSports;
    }
}
