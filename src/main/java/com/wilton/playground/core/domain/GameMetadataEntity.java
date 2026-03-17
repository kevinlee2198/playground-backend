package com.wilton.playground.core.domain;

import com.wilton.playground.common.core.SportType.SportSubtype;

/**
 * Sealed interface for sport-specific game metadata entities.
 * Each sport gets its own metadata table with sport-specific fields.
 */
public sealed interface GameMetadataEntity
        permits BasketballGameMetadata, TennisGameMetadata, FootballGameMetadata, PickleballGameMetadata {

    Long getId();

    SportSubtype getSubtype();
}
