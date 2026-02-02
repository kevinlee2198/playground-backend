package com.wilton.playground.core.service;

import com.wilton.playground.common.core.SportType;
import com.wilton.playground.common.core.SportType.SportSubtype;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameMetadataEntity;
import com.wilton.playground.core.service.dto.GameMetadataRequest;
import java.util.Collection;
import org.springframework.data.domain.Window;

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
    SportSubtype getSubtype(Game game);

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

    /**
     * Load game metadata for a set of game IDs of the same sport type.
     *
     * @param gameIds the game IDs to load metadata for
     * @param sportType the sport type
     * @param scrollable scroll position, limit, and sort
     * @return window of game metadata entities
     */
    Window<GameMetadataEntity> getGameMetadata(Collection<Long> gameIds, SportType sportType, Scrollable scrollable);
}
