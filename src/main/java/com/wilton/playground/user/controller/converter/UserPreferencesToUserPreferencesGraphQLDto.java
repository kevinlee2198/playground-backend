package com.wilton.playground.user.controller.converter;

import com.wilton.playground.user.controller.dto.UserPreferencesGraphQLDto;
import com.wilton.playground.user.domain.UserPreferences;
import java.util.ArrayList;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class UserPreferencesToUserPreferencesGraphQLDto
        implements Converter<UserPreferences, UserPreferencesGraphQLDto> {

    @Override
    public @Nullable UserPreferencesGraphQLDto convert(UserPreferences source) {
        UserPreferencesGraphQLDto destination = new UserPreferencesGraphQLDto();
        destination.setId(source.getId());
        destination.setMeasurementUnit(source.getMeasurementUnit());
        destination.setNotificationsEnabled(source.isNotificationsEnabled());
        destination.setEmailDigestFrequency(source.getEmailDigestFrequency());
        destination.setProfileVisibility(source.getProfileVisibility());
        destination.setShowOnlineStatus(source.isShowOnlineStatus());
        destination.setShowGameHistory(source.isShowGameHistory());
        destination.setShowStatistics(source.isShowStatistics());
        destination.setPreferredSports(new ArrayList<>(source.getPreferredSports()));
        return destination;
    }
}
