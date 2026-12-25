package com.wilton.playground.core.controller.dto.sport.football;

import com.wilton.playground.core.domain.sport.FootballFormat;
import org.springframework.graphql.data.ArgumentValue;

public record FootballGameMetadataInputGraphQLDto(FootballFormat format, ArgumentValue<Integer> periods) {}
