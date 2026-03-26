package com.wilton.playground.user.controller.converter;

import com.wilton.playground.user.controller.dto.UpdateUserPreferencesInputGraphQLDto;
import com.wilton.playground.user.service.dto.UpdateUserPreferencesRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class UpdateUserPreferencesInputGraphQLDtoToUpdateUserPreferencesRequest
        implements Converter<UpdateUserPreferencesInputGraphQLDto, UpdateUserPreferencesRequest> {

    @Override
    public @Nullable UpdateUserPreferencesRequest convert(UpdateUserPreferencesInputGraphQLDto source) {
        UpdateUserPreferencesRequest destination = new UpdateUserPreferencesRequest();
        destination.setMeasurementUnit(source.measurementUnit());
        destination.setNotificationsEnabled(source.notificationsEnabled());
        destination.setEmailDigestFrequency(source.emailDigestFrequency());
        destination.setProfileVisibility(source.profileVisibility());
        destination.setShowOnlineStatus(source.showOnlineStatus());
        destination.setShowGameHistory(source.showGameHistory());
        destination.setShowStatistics(source.showStatistics());
        destination.setPreferredSports(source.preferredSports());
        return destination;
    }
}
