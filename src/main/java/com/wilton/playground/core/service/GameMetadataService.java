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

    boolean updateGameMetadata(Game game, GameMetadataUpdate update);

    /** Gives the game each setting that changes and that is still the old one in the game; the format only if asked. */
    boolean changeWithSeries(Game game, GameMetadataRequest before, GameMetadataRequest after, boolean formatFollows);

    Window<GameMetadataEntity> getGameMetadata(Collection<Long> gameIds, SportType sportType, Scrollable scrollable);
}
