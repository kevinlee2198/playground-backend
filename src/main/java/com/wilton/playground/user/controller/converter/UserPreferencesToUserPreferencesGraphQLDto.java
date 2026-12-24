package com.wilton.playground.user.controller.converter;

import com.wilton.playground.user.controller.dto.UserPreferencesGraphQLDto;
import com.wilton.playground.user.domain.UserPreferences;
import org.springframework.core.convert.converter.Converter;

public class UserPreferencesToUserPreferencesGraphQLDto
        implements Converter<UserPreferences, UserPreferencesGraphQLDto> {

    @Override
    public UserPreferencesGraphQLDto convert(UserPreferences source) {
        UserPreferencesGraphQLDto destination = new UserPreferencesGraphQLDto();
        destination.setId(source.getId());
        destination.setProfileVisibility(source.getProfileVisibility());
        destination.setShowGameHistory(source.isShowGameHistory());
        return destination;
    }
}
