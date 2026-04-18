package com.wilton.playground.user.controller.dto;

import com.wilton.playground.common.shared.AthleticProfileVisibility;
import java.time.LocalDate;
import org.springframework.graphql.data.ArgumentValue;

public record UpdateAthleticProfileInputGraphQLDto(
        ArgumentValue<LocalDate> birthDate,
        ArgumentValue<Float> height,
        ArgumentValue<Float> weight,
        ArgumentValue<AthleticProfileVisibility> athleticProfileVisibility) {}
