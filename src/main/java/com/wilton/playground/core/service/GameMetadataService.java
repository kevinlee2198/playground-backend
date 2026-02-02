package com.wilton.playground.core.service;

import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameMetadataEntity;
import com.wilton.playground.core.service.dto.GameMetadataRequest;

/**
 * Service for managing sport-specific game metadata.
 */
public interface GameMetadataService {

    /**
     * Load the game metadata entity for a game.
     * The game's sportType determines which table to query.
     *
     * @param game the game entity
     * @return the game metadata entity
     */
    GameMetadataEntity getGameMetadata(Game game);

    /**
     * Resolve the SportSubtype for a game by loading its metadata.
     * Used by GameParticipantServiceImpl for participation type and team size checks.
     *
     * @param game the game entity
     * @return the sport subtype
     */
    com.wilton.playground.common.core.SportType.SportSubtype getSubtype(Game game);

    /**
     * Create game metadata from a request. Called during game creation.
     *
     * @param game the game entity
     * @param request the metadata request
     * @return the created game metadata entity
     */
    GameMetadataEntity createGameMetadata(Game game, GameMetadataRequest request);

    /**
     * Update game metadata. Called during game update.
     *
     * @param game the game entity
     * @param request the metadata request
     * @return the updated game metadata entity
     */
    GameMetadataEntity updateGameMetadata(Game game, GameMetadataRequest request);
}
