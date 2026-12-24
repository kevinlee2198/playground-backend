package com.wilton.playground.user.domain;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;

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
    @Column(name = "profile_visibility")
    private ProfileVisibility profileVisibility = ProfileVisibility.PUBLIC;

    @NotNull
    @Column(name = "show_game_history")
    private boolean showGameHistory = true;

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

    public ProfileVisibility getProfileVisibility() {
        return profileVisibility;
    }

    public void setProfileVisibility(ProfileVisibility profileVisibility) {
        this.profileVisibility = profileVisibility;
    }

    public boolean isShowGameHistory() {
        return showGameHistory;
    }

    public void setShowGameHistory(boolean showGameHistory) {
        this.showGameHistory = showGameHistory;
    }
}
