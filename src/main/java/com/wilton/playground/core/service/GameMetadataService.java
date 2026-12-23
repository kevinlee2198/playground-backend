package com.wilton.playground.core.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.sport.GameMetadataEntity;
import com.wilton.playground.core.service.dto.sport.GameMetadataRequest;
import java.util.Collection;
import org.springframework.data.domain.Window;

public interface GameMetadataService {

    GameMetadataEntity getGameMetadata(Game game);

    GameMetadataEntity createGameMetadata(Game game, GameMetadataRequest request);

    /**
     * Sets the settings that the request gives; a null one keeps its value, and so does the format.
     *
     * @return whether a setting got a new value
     */
    boolean updateGameMetadata(Game game, GameMetadataRequest request);

    Window<GameMetadataEntity> getGameMetadata(Collection<Long> gameIds, SportType sportType, Scrollable scrollable);
}
