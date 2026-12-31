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
import com.wilton.playground.core.domain.sport.SoccerGameMetadata;
import com.wilton.playground.core.domain.sport.TennisGameMetadata;
import com.wilton.playground.core.domain.sport.VolleyballGameMetadata;
import com.wilton.playground.core.repository.sport.baseball.BaseballGameMetadataRepository;
import com.wilton.playground.core.repository.sport.basketball.BasketballGameMetadataRepository;
import com.wilton.playground.core.repository.sport.football.FootballGameMetadataRepository;
import com.wilton.playground.core.repository.sport.pickleball.PickleballGameMetadataRepository;
import com.wilton.playground.core.repository.sport.soccer.SoccerGameMetadataRepository;
import com.wilton.playground.core.repository.sport.tennis.TennisGameMetadataRepository;
import com.wilton.playground.core.repository.sport.volleyball.VolleyballGameMetadataRepository;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.dto.sport.BaseballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.BasketballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.FootballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.GameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.GameMetadataUpdate;
import com.wilton.playground.core.service.dto.sport.PickleballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.SoccerGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.TennisGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.VolleyballGameMetadataRequest;
import java.util.Collection;
import java.util.Objects;
import java.util.function.Consumer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.ArgumentValue;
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
    private final SoccerGameMetadataRepository soccerGameMetadataRepository;

    @Autowired
    GameMetadataServiceImpl(
            BaseballGameMetadataRepository baseballGameMetadataRepository,
            BasketballGameMetadataRepository basketballGameMetadataRepository,
            TennisGameMetadataRepository tennisGameMetadataRepository,
            FootballGameMetadataRepository footballGameMetadataRepository,
            PickleballGameMetadataRepository pickleballGameMetadataRepository,
            VolleyballGameMetadataRepository volleyballGameMetadataRepository,
            SoccerGameMetadataRepository soccerGameMetadataRepository) {
        this.baseballGameMetadataRepository = baseballGameMetadataRepository;
        this.basketballGameMetadataRepository = basketballGameMetadataRepository;
        this.tennisGameMetadataRepository = tennisGameMetadataRepository;
        this.footballGameMetadataRepository = footballGameMetadataRepository;
        this.pickleballGameMetadataRepository = pickleballGameMetadataRepository;
        this.volleyballGameMetadataRepository = volleyballGameMetadataRepository;
        this.soccerGameMetadataRepository = soccerGameMetadataRepository;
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
            case SOCCER ->
                soccerGameMetadataRepository
                        .findById(game.getId())
                        .orElseThrow(
                                () -> new ResourceNotFoundException("soccer_game_metadata", "game_id", game.getId()));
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
            case SOCCER ->
                soccerGameMetadataRepository
                        .findByIdIn(gameIds, scrollable.position(), scrollable.limit(), scrollable.sort())
                        .map(m -> m);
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
            case SoccerGameMetadataRequest r -> {
                SoccerGameMetadata metadata = new SoccerGameMetadata();
                metadata.setGame(game);
                metadata.setFormat(r.format());
                metadata.setPeriods(r.periods());
                metadata.setMinutesPerPeriod(r.minutesPerPeriod());
                yield soccerGameMetadataRepository.save(metadata);
            }
        };
    }

    @Override
    @Transactional
    public boolean changeWithSeries(
            Game game, GameMetadataRequest before, GameMetadataRequest after, boolean formatFollows) {
        return switch (getGameMetadata(game)) {
            case BaseballGameMetadata metadata -> {
                BaseballGameMetadataRequest from = (BaseballGameMetadataRequest) before;
                BaseballGameMetadataRequest to = (BaseballGameMetadataRequest) after;
                yield follow(metadata.getInnings(), from.innings(), to.innings(), metadata::setInnings);
            }
            case BasketballGameMetadata metadata -> {
                BasketballGameMetadataRequest from = (BasketballGameMetadataRequest) before;
                BasketballGameMetadataRequest to = (BasketballGameMetadataRequest) after;
                yield (formatFollows && follow(metadata.getFormat(), from.format(), to.format(), metadata::setFormat))
                        | follow(metadata.getPeriods(), from.periods(), to.periods(), metadata::setPeriods);
            }
            case TennisGameMetadata metadata -> {
                TennisGameMetadataRequest from = (TennisGameMetadataRequest) before;
                TennisGameMetadataRequest to = (TennisGameMetadataRequest) after;
                yield (formatFollows && follow(metadata.getFormat(), from.format(), to.format(), metadata::setFormat))
                        | follow(metadata.getBestOf(), from.bestOf(), to.bestOf(), metadata::setBestOf)
                        | follow(
                                metadata.getTiebreakFinalSet(),
                                from.tiebreakFinalSet(),
                                to.tiebreakFinalSet(),
                                metadata::setTiebreakFinalSet);
            }
            case FootballGameMetadata metadata -> {
                FootballGameMetadataRequest from = (FootballGameMetadataRequest) before;
                FootballGameMetadataRequest to = (FootballGameMetadataRequest) after;
                yield (formatFollows && follow(metadata.getFormat(), from.format(), to.format(), metadata::setFormat))
                        | follow(metadata.getPeriods(), from.periods(), to.periods(), metadata::setPeriods);
            }
            case PickleballGameMetadata metadata -> {
                PickleballGameMetadataRequest from = (PickleballGameMetadataRequest) before;
                PickleballGameMetadataRequest to = (PickleballGameMetadataRequest) after;
                yield (formatFollows && follow(metadata.getFormat(), from.format(), to.format(), metadata::setFormat))
                        | follow(metadata.getBestOf(), from.bestOf(), to.bestOf(), metadata::setBestOf)
                        | follow(
                                metadata.getPointsPerGame(),
                                from.pointsPerGame(),
                                to.pointsPerGame(),
                                metadata::setPointsPerGame)
                        | follow(metadata.getWinByTwo(), from.winByTwo(), to.winByTwo(), metadata::setWinByTwo)
                        | follow(
                                metadata.getScoringType(),
                                from.scoringType(),
                                to.scoringType(),
                                metadata::setScoringType);
            }
            case VolleyballGameMetadata metadata -> {
                VolleyballGameMetadataRequest from = (VolleyballGameMetadataRequest) before;
                VolleyballGameMetadataRequest to = (VolleyballGameMetadataRequest) after;
                yield (formatFollows && follow(metadata.getFormat(), from.format(), to.format(), metadata::setFormat))
                        | follow(metadata.getBestOf(), from.bestOf(), to.bestOf(), metadata::setBestOf)
                        | follow(
                                metadata.getPointsPerSet(),
                                from.pointsPerSet(),
                                to.pointsPerSet(),
                                metadata::setPointsPerSet)
                        | follow(
                                metadata.getPointsPerFinalSet(),
                                from.pointsPerFinalSet(),
                                to.pointsPerFinalSet(),
                                metadata::setPointsPerFinalSet)
                        | follow(metadata.getWinByTwo(), from.winByTwo(), to.winByTwo(), metadata::setWinByTwo);
            }
            case SoccerGameMetadata metadata -> {
                SoccerGameMetadataRequest from = (SoccerGameMetadataRequest) before;
                SoccerGameMetadataRequest to = (SoccerGameMetadataRequest) after;
                yield (formatFollows && follow(metadata.getFormat(), from.format(), to.format(), metadata::setFormat))
                        | follow(metadata.getPeriods(), from.periods(), to.periods(), metadata::setPeriods)
                        | follow(
                                metadata.getMinutesPerPeriod(),
                                from.minutesPerPeriod(),
                                to.minutesPerPeriod(),
                                metadata::setMinutesPerPeriod);
            }
        };
    }

    private static <T> boolean follow(T current, T before, T after, Consumer<T> setter) {
        if (Objects.equals(before, after) || !Objects.equals(current, before)) {
            return false;
        }
        setter.accept(after);
        return true;
    }

    @Override
    @Transactional
    public boolean updateGameMetadata(Game game, GameMetadataUpdate update) {
        return switch (update) {
            case GameMetadataUpdate.Baseball u -> {
                BaseballGameMetadata metadata = baseballGameMetadataRepository
                        .findById(game.getId())
                        .orElseThrow(
                                () -> new ResourceNotFoundException("baseball_game_metadata", "game_id", game.getId()));
                boolean changed = setIfChanged(u.innings(), metadata.getInnings(), metadata::setInnings);
                baseballGameMetadataRepository.save(metadata);
                yield changed;
            }
            case GameMetadataUpdate.Basketball u -> {
                BasketballGameMetadata metadata = basketballGameMetadataRepository
                        .findById(game.getId())
                        .orElseThrow(() ->
                                new ResourceNotFoundException("basketball_game_metadata", "game_id", game.getId()));
                boolean changed = setIfChanged(u.periods(), metadata.getPeriods(), metadata::setPeriods);
                basketballGameMetadataRepository.save(metadata);
                yield changed;
            }
            case GameMetadataUpdate.Tennis u -> {
                TennisGameMetadata metadata = tennisGameMetadataRepository
                        .findById(game.getId())
                        .orElseThrow(
                                () -> new ResourceNotFoundException("tennis_game_metadata", "game_id", game.getId()));
                boolean changed = setIfChanged(u.bestOf(), metadata.getBestOf(), metadata::setBestOf)
                        | setIfChanged(
                                u.tiebreakFinalSet(), metadata.getTiebreakFinalSet(), metadata::setTiebreakFinalSet);
                tennisGameMetadataRepository.save(metadata);
                yield changed;
            }
            case GameMetadataUpdate.Football u -> {
                FootballGameMetadata metadata = footballGameMetadataRepository
                        .findById(game.getId())
                        .orElseThrow(
                                () -> new ResourceNotFoundException("football_game_metadata", "game_id", game.getId()));
                boolean changed = setIfChanged(u.periods(), metadata.getPeriods(), metadata::setPeriods);
                footballGameMetadataRepository.save(metadata);
                yield changed;
            }
            case GameMetadataUpdate.Pickleball u -> {
                PickleballGameMetadata metadata = pickleballGameMetadataRepository
                        .findById(game.getId())
                        .orElseThrow(() ->
                                new ResourceNotFoundException("pickleball_game_metadata", "game_id", game.getId()));
                boolean changed = setIfChanged(u.bestOf(), metadata.getBestOf(), metadata::setBestOf)
                        | setIfChanged(u.pointsPerGame(), metadata.getPointsPerGame(), metadata::setPointsPerGame)
                        | setIfChanged(u.winByTwo(), metadata.getWinByTwo(), metadata::setWinByTwo)
                        | setIfChanged(u.scoringType(), metadata.getScoringType(), metadata::setScoringType);
                pickleballGameMetadataRepository.save(metadata);
                yield changed;
            }
            case GameMetadataUpdate.Volleyball u -> {
                VolleyballGameMetadata metadata = volleyballGameMetadataRepository
                        .findById(game.getId())
                        .orElseThrow(() ->
                                new ResourceNotFoundException("volleyball_game_metadata", "game_id", game.getId()));
                boolean changed = setIfChanged(u.bestOf(), metadata.getBestOf(), metadata::setBestOf)
                        | setIfChanged(u.pointsPerSet(), metadata.getPointsPerSet(), metadata::setPointsPerSet)
                        | setIfChanged(
                                u.pointsPerFinalSet(), metadata.getPointsPerFinalSet(), metadata::setPointsPerFinalSet)
                        | setIfChanged(u.winByTwo(), metadata.getWinByTwo(), metadata::setWinByTwo);
                volleyballGameMetadataRepository.save(metadata);
                yield changed;
            }
            case GameMetadataUpdate.Soccer u -> {
                SoccerGameMetadata metadata = soccerGameMetadataRepository
                        .findById(game.getId())
                        .orElseThrow(
                                () -> new ResourceNotFoundException("soccer_game_metadata", "game_id", game.getId()));
                boolean changed = setIfChanged(u.periods(), metadata.getPeriods(), metadata::setPeriods)
                        | setIfChanged(
                                u.minutesPerPeriod(), metadata.getMinutesPerPeriod(), metadata::setMinutesPerPeriod);
                soccerGameMetadataRepository.save(metadata);
                yield changed;
            }
        };
    }

    private static <T> boolean setIfChanged(ArgumentValue<T> requested, T current, Consumer<T> setter) {
        if (requested.isOmitted() || Objects.equals(requested.value(), current)) {
            return false;
        }
        setter.accept(requested.value());
        return true;
    }
}
