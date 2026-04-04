package com.wilton.playground.user.controller.dto;

import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.user.domain.EmailDigestFrequency;
import com.wilton.playground.user.domain.MeasurementUnit;
import com.wilton.playground.user.domain.ProfileVisibility;
import java.util.List;

public class UserPreferencesGraphQLDto {
    private Long id;
    private MeasurementUnit measurementUnit;
    private Boolean notificationsEnabled;
    private EmailDigestFrequency emailDigestFrequency;
    private ProfileVisibility profileVisibility;
    private Boolean showOnlineStatus;
    private Boolean showGameHistory;
    private Boolean showStatistics;
    private List<SportType> preferredSports;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public MeasurementUnit getMeasurementUnit() {
        return measurementUnit;
    }

    public void setMeasurementUnit(MeasurementUnit measurementUnit) {
        this.measurementUnit = measurementUnit;
    }

    public Boolean getNotificationsEnabled() {
        return notificationsEnabled;
    }

    public void setNotificationsEnabled(Boolean notificationsEnabled) {
        this.notificationsEnabled = notificationsEnabled;
    }

    public EmailDigestFrequency getEmailDigestFrequency() {
        return emailDigestFrequency;
    }

    public void setEmailDigestFrequency(EmailDigestFrequency emailDigestFrequency) {
        this.emailDigestFrequency = emailDigestFrequency;
    }

    public ProfileVisibility getProfileVisibility() {
        return profileVisibility;
    }

    public void setProfileVisibility(ProfileVisibility profileVisibility) {
        this.profileVisibility = profileVisibility;
    }

    public Boolean getShowOnlineStatus() {
        return showOnlineStatus;
    }

    public void setShowOnlineStatus(Boolean showOnlineStatus) {
        this.showOnlineStatus = showOnlineStatus;
    }

    public Boolean getShowGameHistory() {
        return showGameHistory;
    }

    public void setShowGameHistory(Boolean showGameHistory) {
        this.showGameHistory = showGameHistory;
    }

    public Boolean getShowStatistics() {
        return showStatistics;
    }

    public void setShowStatistics(Boolean showStatistics) {
        this.showStatistics = showStatistics;
    }

    public List<SportType> getPreferredSports() {
        return preferredSports;
    }

    public void setPreferredSports(List<SportType> preferredSports) {
        this.preferredSports = preferredSports;
    }
}
