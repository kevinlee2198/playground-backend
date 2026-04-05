package com.wilton.playground.user.controller.dto;

import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.user.domain.EmailDigestFrequency;
import com.wilton.playground.user.domain.MeasurementUnit;
import com.wilton.playground.user.domain.ProfileVisibility;
import java.util.Set;
import org.springframework.graphql.data.ArgumentValue;

public record UpdateUserPreferencesInputGraphQLDto(
        ArgumentValue<MeasurementUnit> measurementUnit,
        ArgumentValue<Boolean> notificationsEnabled,
        ArgumentValue<EmailDigestFrequency> emailDigestFrequency,
        ArgumentValue<ProfileVisibility> profileVisibility,
        ArgumentValue<Boolean> showOnlineStatus,
        ArgumentValue<Boolean> showGameHistory,
        ArgumentValue<Boolean> showStatistics,
        ArgumentValue<Set<SportType>> preferredSports) {}
