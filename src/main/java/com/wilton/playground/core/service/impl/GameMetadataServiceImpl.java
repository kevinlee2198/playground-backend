package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.sport.BaseballGameMetadata;
import com.wilton.playground.core.domain.sport.BasketballGameMetadata;
import com.wilton.playground.core.domain.sport.FootballGameMetadata;
import com.wilton.playground.core.domain.sport.GameMetadataEntity;
import com.wilton.playground.core.domain.sport.PickleballGameMetadata;
import com.wilton.playground.core.domain.sport.TennisGameMetadata;
import com.wilton.playground.core.domain.sport.VolleyballGameMetadata;
import com.wilton.playground.core.repository.sport.baseball.BaseballGameMetadataRepository;
import com.wilton.playground.core.repository.sport.basketball.BasketballGameMetadataRepository;
import com.wilton.playground.core.repository.sport.football.FootballGameMetadataRepository;
import com.wilton.playground.core.repository.sport.pickleball.PickleballGameMetadataRepository;
import com.wilton.playground.core.repository.sport.tennis.TennisGameMetadataRepository;
import com.wilton.playground.core.repository.sport.volleyball.VolleyballGameMetadataRepository;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.dto.sport.BaseballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.BasketballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.FootballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.GameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.PickleballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.TennisGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.VolleyballGameMetadataRequest;
import java.util.Collection;
import java.util.function.Consumer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Window;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class GameMetadataServiceImpl implements GameMetadataService {

    private final BaseballGameMetadataRepository baseballGameMetadataRepository;
    private final BasketballGameMetadataRepository basketballGameMetadataRepository;
    private final TennisGameMetadataRepository tennisGameMetadataRepository;
    private final FootballGameMetadataRepository footballGameMetadataRepository;
    private final PickleballGameMetadataRepository pickleballGameMetadataRepository;
    private final VolleyballGameMetadataRepository volleyballGameMetadataRepository;

    @Autowired
    GameMetadataServiceImpl(
            BaseballGameMetadataRepository baseballGameMetadataRepository,
            BasketballGameMetadataRepository basketballGameMetadataRepository,
            TennisGameMetadataRepository tennisGameMetadataRepository,
            FootballGameMetadataRepository footballGameMetadataRepository,
            PickleballGameMetadataRepository pickleballGameMetadataRepository,
            VolleyballGameMetadataRepository volleyballGameMetadataRepository) {
        this.baseballGameMetadataRepository = baseballGameMetadataRepository;
        this.basketballGameMetadataRepository = basketballGameMetadataRepository;
        this.tennisGameMetadataRepository = tennisGameMetadataRepository;
        this.footballGameMetadataRepository = footballGameMetadataRepository;
        this.pickleballGameMetadataRepository = pickleballGameMetadataRepository;
        this.volleyballGameMetadataRepository = volleyballGameMetadataRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public GameMetadataEntity getGameMetadata(Game game) {
        return switch (game.getSportType()) {
            case BASEBALL ->
                baseballGameMetadataRepository
                        .findById(game.getId())
                        .orElseThrow(
                                () -> new ResourceNotFoundException("baseball_game_metadata", "game_id", game.getId()));
            case BASKETBALL ->
                basketballGameMetadataRepository
                        .findById(game.getId())
                        .orElseThrow(() ->
                                new ResourceNotFoundException("basketball_game_metadata", "game_id", game.getId()));
            case TENNIS ->
                tennisGameMetadataRepository
                        .findById(game.getId())
                        .orElseThrow(
                                () -> new ResourceNotFoundException("tennis_game_metadata", "game_id", game.getId()));
            case FOOTBALL ->
                footballGameMetadataRepository
                        .findById(game.getId())
                        .orElseThrow(
                                () -> new ResourceNotFoundException("football_game_metadata", "game_id", game.getId()));
            case PICKLEBALL ->
                pickleballGameMetadataRepository
                        .findById(game.getId())
                        .orElseThrow(() ->
                                new ResourceNotFoundException("pickleball_game_metadata", "game_id", game.getId()));
            case VOLLEYBALL ->
                volleyballGameMetadataRepository
                        .findById(game.getId())
                        .orElseThrow(() ->
                                new ResourceNotFoundException("volleyball_game_metadata", "game_id", game.getId()));
            default ->
                throw new UnsupportedOperationException(
                        "Metadata not supported for sport type: " + game.getSportType());
        };
    }

    @Override
    @Transactional(readOnly = true)
    public Window<GameMetadataEntity> getGameMetadata(
            Collection<Long> gameIds, SportType sportType, Scrollable scrollable) {
        return switch (sportType) {
            case BASEBALL ->
                baseballGameMetadataRepository
                        .findByIdIn(gameIds, scrollable.position(), scrollable.limit(), scrollable.sort())
                        .map(m -> m);
            case BASKETBALL ->
                basketballGameMetadataRepository
                        .findByIdIn(gameIds, scrollable.position(), scrollable.limit(), scrollable.sort())
                        .map(m -> m);
            case TENNIS ->
                tennisGameMetadataRepository
                        .findByIdIn(gameIds, scrollable.position(), scrollable.limit(), scrollable.sort())
                        .map(m -> m);
            case FOOTBALL ->
                footballGameMetadataRepository
                        .findByIdIn(gameIds, scrollable.position(), scrollable.limit(), scrollable.sort())
                        .map(m -> m);
            case PICKLEBALL ->
                pickleballGameMetadataRepository
                        .findByIdIn(gameIds, scrollable.position(), scrollable.limit(), scrollable.sort())
                        .map(m -> m);
            case VOLLEYBALL ->
                volleyballGameMetadataRepository
                        .findByIdIn(gameIds, scrollable.position(), scrollable.limit(), scrollable.sort())
                        .map(m -> m);
            default -> throw new UnsupportedOperationException("Metadata not supported for sport type: " + sportType);
        };
    }

    @Override
    @Transactional
    public GameMetadataEntity createGameMetadata(Game game, GameMetadataRequest request) {
        return switch (request) {
            case BaseballGameMetadataRequest r -> {
                BaseballGameMetadata metadata = new BaseballGameMetadata();
                metadata.setGame(game);
                metadata.setInnings(r.innings());
                yield baseballGameMetadataRepository.save(metadata);
            }
            case BasketballGameMetadataRequest r -> {
                BasketballGameMetadata metadata = new BasketballGameMetadata();
                metadata.setGame(game);
                metadata.setFormat(r.format());
                metadata.setPeriods(r.periods());
                yield basketballGameMetadataRepository.save(metadata);
            }
            case TennisGameMetadataRequest r -> {
                TennisGameMetadata metadata = new TennisGameMetadata();
                metadata.setGame(game);
                metadata.setFormat(r.format());
                metadata.setBestOf(r.bestOf());
                metadata.setTiebreakFinalSet(r.tiebreakFinalSet());
                yield tennisGameMetadataRepository.save(metadata);
            }
            case FootballGameMetadataRequest r -> {
                FootballGameMetadata metadata = new FootballGameMetadata();
                metadata.setGame(game);
                metadata.setFormat(r.format());
                metadata.setPeriods(r.periods());
                yield footballGameMetadataRepository.save(metadata);
            }
            case PickleballGameMetadataRequest r -> {
                PickleballGameMetadata metadata = new PickleballGameMetadata();
                metadata.setGame(game);
                metadata.setFormat(r.format());
                metadata.setBestOf(r.bestOf());
                metadata.setPointsPerGame(r.pointsPerGame());
                metadata.setWinByTwo(r.winByTwo());
                metadata.setScoringType(r.scoringType());
                yield pickleballGameMetadataRepository.save(metadata);
            }
            case VolleyballGameMetadataRequest r -> {
                VolleyballGameMetadata metadata = new VolleyballGameMetadata();
                metadata.setGame(game);
                metadata.setFormat(r.format());
                metadata.setBestOf(r.bestOf());
                metadata.setPointsPerSet(r.pointsPerSet());
                metadata.setPointsPerFinalSet(r.pointsPerFinalSet());
                metadata.setWinByTwo(r.winByTwo());
                yield volleyballGameMetadataRepository.save(metadata);
            }
        };
    }

    @Override
    @Transactional
    public boolean updateGameMetadata(Game game, GameMetadataRequest request) {
        return switch (request) {
            case BaseballGameMetadataRequest r -> {
                BaseballGameMetadata metadata = baseballGameMetadataRepository
                        .findById(game.getId())
                        .orElseThrow(
                                () -> new ResourceNotFoundException("baseball_game_metadata", "game_id", game.getId()));
                boolean changed = setIfChanged(r.innings(), metadata.getInnings(), metadata::setInnings);
                baseballGameMetadataRepository.save(metadata);
                yield changed;
            }
            case BasketballGameMetadataRequest r -> {
                BasketballGameMetadata metadata = basketballGameMetadataRepository
                        .findById(game.getId())
                        .orElseThrow(() ->
                                new ResourceNotFoundException("basketball_game_metadata", "game_id", game.getId()));
                boolean changed = setIfChanged(r.periods(), metadata.getPeriods(), metadata::setPeriods);
                basketballGameMetadataRepository.save(metadata);
                yield changed;
            }
            case TennisGameMetadataRequest r -> {
                TennisGameMetadata metadata = tennisGameMetadataRepository
                        .findById(game.getId())
                        .orElseThrow(
                                () -> new ResourceNotFoundException("tennis_game_metadata", "game_id", game.getId()));
                boolean changed = setIfChanged(r.bestOf(), metadata.getBestOf(), metadata::setBestOf)
                        | setIfChanged(
                                r.tiebreakFinalSet(), metadata.getTiebreakFinalSet(), metadata::setTiebreakFinalSet);
                tennisGameMetadataRepository.save(metadata);
                yield changed;
            }
            case FootballGameMetadataRequest r -> {
                FootballGameMetadata metadata = footballGameMetadataRepository
                        .findById(game.getId())
                        .orElseThrow(
                                () -> new ResourceNotFoundException("football_game_metadata", "game_id", game.getId()));
                boolean changed = setIfChanged(r.periods(), metadata.getPeriods(), metadata::setPeriods);
                footballGameMetadataRepository.save(metadata);
                yield changed;
            }
            case PickleballGameMetadataRequest r -> {
                PickleballGameMetadata metadata = pickleballGameMetadataRepository
                        .findById(game.getId())
                        .orElseThrow(() ->
                                new ResourceNotFoundException("pickleball_game_metadata", "game_id", game.getId()));
                boolean changed = setIfChanged(r.bestOf(), metadata.getBestOf(), metadata::setBestOf)
                        | setIfChanged(r.pointsPerGame(), metadata.getPointsPerGame(), metadata::setPointsPerGame)
                        | setIfChanged(r.winByTwo(), metadata.getWinByTwo(), metadata::setWinByTwo)
                        | setIfChanged(r.scoringType(), metadata.getScoringType(), metadata::setScoringType);
                pickleballGameMetadataRepository.save(metadata);
                yield changed;
            }
            case VolleyballGameMetadataRequest r -> {
                VolleyballGameMetadata metadata = volleyballGameMetadataRepository
                        .findById(game.getId())
                        .orElseThrow(() ->
                                new ResourceNotFoundException("volleyball_game_metadata", "game_id", game.getId()));
                boolean changed = setIfChanged(r.bestOf(), metadata.getBestOf(), metadata::setBestOf)
                        | setIfChanged(r.pointsPerSet(), metadata.getPointsPerSet(), metadata::setPointsPerSet)
                        | setIfChanged(
                                r.pointsPerFinalSet(), metadata.getPointsPerFinalSet(), metadata::setPointsPerFinalSet)
                        | setIfChanged(r.winByTwo(), metadata.getWinByTwo(), metadata::setWinByTwo);
                volleyballGameMetadataRepository.save(metadata);
                yield changed;
            }
        };
    }

    private static <T> boolean setIfChanged(T requested, T current, Consumer<T> setter) {
        if (requested == null || requested.equals(current)) {
            return false;
        }
        setter.accept(requested);
        return true;
    }
}
