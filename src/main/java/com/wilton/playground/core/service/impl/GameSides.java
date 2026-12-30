package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.exception.FullException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.repository.GameAthleteRepository;
import com.wilton.playground.core.repository.GameSideRepository;
import com.wilton.playground.core.service.GameMetadataService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
class GameSides {

    private final GameSideRepository gameSideRepository;
    private final GameAthleteRepository gameAthleteRepository;
    private final GameMetadataService gameMetadataService;

    @Autowired
    GameSides(
            GameSideRepository gameSideRepository,
            GameAthleteRepository gameAthleteRepository,
            GameMetadataService gameMetadataService) {
        this.gameSideRepository = gameSideRepository;
        this.gameAthleteRepository = gameAthleteRepository;
        this.gameMetadataService = gameMetadataService;
    }

    GameSide newSide(Game game) {
        GameSide side = new GameSide();
        side.setGame(game);
        side.setSideNumber(gameSideRepository.nextSideNumber(game.getId()));
        return side;
    }

    GameSide addSinglesSide(Game game) {
        if (!hasRoomForASide(game)) {
            throw new FullException();
        }
        return gameSideRepository.save(newSide(game));
    }

    boolean hasRoomForASide(Game game) {
        return ParticipationRule.allowsSidesOf(gameSideRepository.countByGame_Id(game.getId()) + 1);
    }

    GameSide lockSideWithRoom(Long sideId, Game game) {
        GameSide side = gameSideRepository
                .findWithLockByIdAndGame_Id(sideId, game.getId())
                .orElseThrow(() -> new ResourceNotFoundException("game-side", "id", sideId));
        if (!ruleOf(game).allowsTeamOf(gameAthleteRepository.countBySide_IdAndPlaysTrue(sideId) + 1)) {
            throw new FullException();
        }
        return side;
    }

    ParticipationRule ruleOf(Game game) {
        return ParticipationRule.of(gameMetadataService.getGameMetadata(game));
    }
}
