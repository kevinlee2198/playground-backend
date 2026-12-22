package com.wilton.playground.user.controller.converter;

import com.wilton.playground.user.controller.dto.UpdateAthleticProfileInputGraphQLDto;
import com.wilton.playground.user.service.dto.UpdateAthleticProfileRequest;
import org.springframework.core.convert.converter.Converter;

public class UpdateAthleticProfileInputGraphQLDtoToUpdateAthleticProfileRequest
        implements Converter<UpdateAthleticProfileInputGraphQLDto, UpdateAthleticProfileRequest> {
    @Override
    public UpdateAthleticProfileRequest convert(UpdateAthleticProfileInputGraphQLDto source) {
        UpdateAthleticProfileRequest destination = new UpdateAthleticProfileRequest();
        destination.setBirthDate(source.birthDate());
        destination.setHeight(source.height());
        destination.setWeight(source.weight());
        destination.setAthleticProfileVisibility(source.athleticProfileVisibility());
        return destination;
    }
}
