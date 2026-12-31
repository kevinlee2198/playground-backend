package com.wilton.playground.user.controller.dto;

import com.wilton.playground.common.shared.AthleticProfileVisibility;
import org.springframework.graphql.data.ArgumentValue;

public record UpdateAthleticProfileInputGraphQLDto(
        ArgumentValue<Float> height,
        ArgumentValue<Float> weight,
        ArgumentValue<AthleticProfileVisibility> athleticProfileVisibility) {}
