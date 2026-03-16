package com.wilton.playground.core.controller.dto.sport;

import com.wilton.playground.common.core.SportType.SportSubtype;

public record BasketballGameMetadataGraphQLDto(SportSubtype subtype, Integer periods) {}
