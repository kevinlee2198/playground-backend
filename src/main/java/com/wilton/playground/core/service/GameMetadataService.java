package com.wilton.playground.core.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.sport.GameMetadataEntity;
import com.wilton.playground.core.service.dto.sport.GameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.GameMetadataUpdate;
import java.util.Collection;
import org.springframework.data.domain.Window;

public interface GameMetadataService {

    GameMetadataEntity getGameMetadata(Game game);

    GameMetadataEntity createGameMetadata(Game game, GameMetadataRequest request);

    /**
     * An omitted setting keeps its value and null clears it. Tennis settings cannot be cleared.
     *
     * @return whether a setting changed
     */
    boolean updateGameMetadata(Game game, GameMetadataUpdate update);

    Window<GameMetadataEntity> getGameMetadata(Collection<Long> gameIds, SportType sportType, Scrollable scrollable);
}
