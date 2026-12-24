package com.wilton.playground.user.controller.converter;

import com.wilton.playground.user.controller.dto.UpdateUserPreferencesInputGraphQLDto;
import com.wilton.playground.user.service.dto.UpdateUserPreferencesRequest;
import org.springframework.core.convert.converter.Converter;

public class UpdateUserPreferencesInputGraphQLDtoToUpdateUserPreferencesRequest
        implements Converter<UpdateUserPreferencesInputGraphQLDto, UpdateUserPreferencesRequest> {

    @Override
    public UpdateUserPreferencesRequest convert(UpdateUserPreferencesInputGraphQLDto source) {
        UpdateUserPreferencesRequest destination = new UpdateUserPreferencesRequest();
        destination.setProfileVisibility(source.profileVisibility());
        destination.setShowGameHistory(source.showGameHistory());
        return destination;
    }
}
