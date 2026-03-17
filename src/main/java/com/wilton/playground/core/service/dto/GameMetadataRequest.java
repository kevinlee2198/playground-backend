package com.wilton.playground.core.service.dto;

import com.wilton.playground.common.core.SportType;

/**
 * Sealed interface for sport-specific game metadata requests.
 * Used for both creating and updating game metadata.
 */
public sealed interface GameMetadataRequest
        permits BasketballGameMetadataRequest,
                TennisGameMetadataRequest,
                FootballGameMetadataRequest,
                PickleballGameMetadataRequest {

    SportType.SportSubtype getSubtype();
}
