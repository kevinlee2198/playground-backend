package com.wilton.playground.user.domain;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import com.wilton.playground.common.shared.SportType;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;
import java.util.HashSet;
import java.util.Set;

@Entity
@Table(name = "user_preferences")
public class UserPreferences extends AbstractAuditingEntity<Long> {
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "user_preferences_seq_gen")
    @SequenceGenerator(name = "user_preferences_seq_gen", sequenceName = "user_preferences_seq", allocationSize = 50)
    @Column(name = "id")
    private Long id;

    @NotNull
    @OneToOne
    @JoinColumn(name = "user_id")
    private PlaygroundUser playgroundUser;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "measurement_unit")
    private MeasurementUnit measurementUnit = MeasurementUnit.METRIC;

    @NotNull
    @Column(name = "notifications_enabled")
    private boolean notificationsEnabled = true;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "email_digest_frequency")
    private EmailDigestFrequency emailDigestFrequency = EmailDigestFrequency.WEEKLY;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "profile_visibility")
    private ProfileVisibility profileVisibility = ProfileVisibility.PUBLIC;

    @NotNull
    @Column(name = "show_online_status")
    private boolean showOnlineStatus = true;

    @NotNull
    @Column(name = "show_game_history")
    private boolean showGameHistory = true;

    @NotNull
    @Column(name = "show_statistics")
    private boolean showStatistics = true;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "user_preferred_sport", joinColumns = @JoinColumn(name = "user_preferences_id"))
    @Enumerated(EnumType.STRING)
    @Column(name = "sport_type")
    private Set<SportType> preferredSports = new HashSet<>();

    public UserPreferences() {}

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public PlaygroundUser getPlaygroundUser() {
        return playgroundUser;
    }

    public void setPlaygroundUser(PlaygroundUser playgroundUser) {
        this.playgroundUser = playgroundUser;
    }

    public MeasurementUnit getMeasurementUnit() {
        return measurementUnit;
    }

    public void setMeasurementUnit(MeasurementUnit measurementUnit) {
        this.measurementUnit = measurementUnit;
    }

    public boolean isNotificationsEnabled() {
        return notificationsEnabled;
    }

    public void setNotificationsEnabled(boolean notificationsEnabled) {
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

    public boolean isShowOnlineStatus() {
        return showOnlineStatus;
    }

    public void setShowOnlineStatus(boolean showOnlineStatus) {
        this.showOnlineStatus = showOnlineStatus;
    }

    public boolean isShowGameHistory() {
        return showGameHistory;
    }

    public void setShowGameHistory(boolean showGameHistory) {
        this.showGameHistory = showGameHistory;
    }

    public boolean isShowStatistics() {
        return showStatistics;
    }

    public void setShowStatistics(boolean showStatistics) {
        this.showStatistics = showStatistics;
    }

    public Set<SportType> getPreferredSports() {
        return preferredSports;
    }

    public void setPreferredSports(Set<SportType> preferredSports) {
        this.preferredSports = preferredSports;
    }
}
