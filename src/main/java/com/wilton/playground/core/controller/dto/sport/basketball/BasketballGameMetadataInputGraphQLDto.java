package com.wilton.playground.core.controller.dto.sport.basketball;

import com.wilton.playground.core.domain.sport.BasketballFormat;
import org.springframework.graphql.data.ArgumentValue;

public record BasketballGameMetadataInputGraphQLDto(BasketballFormat format, ArgumentValue<Integer> periods) {}
