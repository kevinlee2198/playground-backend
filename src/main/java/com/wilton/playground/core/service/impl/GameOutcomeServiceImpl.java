package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.domain.sport.BaseballTeamMetadata;
import com.wilton.playground.core.domain.sport.BasketballTeamMetadata;
import com.wilton.playground.core.domain.sport.FootballTeamMetadata;
import com.wilton.playground.core.domain.sport.PickleballTeamMetadata;
import com.wilton.playground.core.domain.sport.TennisTeamMetadata;
import com.wilton.playground.core.domain.sport.VolleyballTeamMetadata;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import com.wilton.playground.core.repository.sport.baseball.BaseballTeamMetadataRepository;
import com.wilton.playground.core.repository.sport.basketball.BasketballTeamMetadataRepository;
import com.wilton.playground.core.repository.sport.football.FootballTeamMetadataRepository;
import com.wilton.playground.core.repository.sport.pickleball.PickleballTeamMetadataRepository;
import com.wilton.playground.core.repository.sport.tennis.TennisTeamMetadataRepository;
import com.wilton.playground.core.repository.sport.volleyball.VolleyballTeamMetadataRepository;
import com.wilton.playground.core.service.GameOutcomeService;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GameOutcomeServiceImpl implements GameOutcomeService {

    private final GameRepository gameRepository;
    private final TeamInstanceRepository teamInstanceRepository;
    private final BasketballTeamMetadataRepository basketballRepo;
    private final FootballTeamMetadataRepository footballRepo;
    private final BaseballTeamMetadataRepository baseballRepo;
    private final TennisTeamMetadataRepository tennisRepo;
    private final VolleyballTeamMetadataRepository volleyballRepo;
    private final PickleballTeamMetadataRepository pickleballRepo;

    @Autowired
    public GameOutcomeServiceImpl(
            GameRepository gameRepository,
            TeamInstanceRepository teamInstanceRepository,
            BasketballTeamMetadataRepository basketballRepo,
            FootballTeamMetadataRepository footballRepo,
            BaseballTeamMetadataRepository baseballRepo,
            TennisTeamMetadataRepository tennisRepo,
            VolleyballTeamMetadataRepository volleyballRepo,
            PickleballTeamMetadataRepository pickleballRepo) {
        this.gameRepository = gameRepository;
        this.teamInstanceRepository = teamInstanceRepository;
        this.basketballRepo = basketballRepo;
        this.footballRepo = footballRepo;
        this.baseballRepo = baseballRepo;
        this.tennisRepo = tennisRepo;
        this.volleyballRepo = volleyballRepo;
        this.pickleballRepo = pickleballRepo;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Long> getGameWinner(Long gameId) {
        return getGameWinners(List.of(gameId)).getOrDefault(gameId, Optional.empty());
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, Optional<Long>> getGameWinners(Collection<Long> gameIds) {
        if (gameIds.isEmpty()) {
            return Map.of();
        }

        Map<Long, SportType> sportByGameId = new HashMap<>();
        for (Game game : gameRepository.findAllById(gameIds)) {
            sportByGameId.put(game.getId(), game.getSportType());
        }
        if (sportByGameId.isEmpty()) {
            return Map.of();
        }

        Map<Long, List<Long>> teamInstanceIdsByGameId = new HashMap<>();
        Map<SportType, Set<Long>> teamInstanceIdsBySport = new HashMap<>();
        for (TeamInstance ti : teamInstanceRepository.findByGame_IdIn(sportByGameId.keySet())) {
            Long gameId = ti.getGame().getId();
            SportType sport = sportByGameId.get(gameId);
            teamInstanceIdsByGameId
                    .computeIfAbsent(gameId, _ -> new ArrayList<>())
                    .add(ti.getId());
            teamInstanceIdsBySport.computeIfAbsent(sport, _ -> new HashSet<>()).add(ti.getId());
        }

        Map<Long, Integer> scoreByTeamInstanceId = new HashMap<>();
        for (Map.Entry<SportType, Set<Long>> entry : teamInstanceIdsBySport.entrySet()) {
            scoreByTeamInstanceId.putAll(loadScores(entry.getKey(), entry.getValue()));
        }

        Map<Long, Optional<Long>> result = new HashMap<>();
        for (Long gameId : sportByGameId.keySet()) {
            List<Long> tiIds = teamInstanceIdsByGameId.getOrDefault(gameId, List.of());
            result.put(gameId, resolveWinner(tiIds, scoreByTeamInstanceId));
        }
        return result;
    }

    /**
     * Returns the winning {@code TeamInstance.id}, or empty when the game does not have exactly
     * two team instances or when the two scores are equal. None of the six current sports allow
     * draws (see {@code Game.sportAllowsDraws}), so an equal score means "scores not yet
     * entered" — equivalent to no determinable winner from the standings perspective.
     */
    private Optional<Long> resolveWinner(List<Long> teamInstanceIds, Map<Long, Integer> scoreByTeamInstanceId) {
        if (teamInstanceIds.size() != 2) {
            return Optional.empty();
        }
        Long firstId = teamInstanceIds.get(0);
        Long secondId = teamInstanceIds.get(1);
        int first = scoreByTeamInstanceId.getOrDefault(firstId, 0);
        int second = scoreByTeamInstanceId.getOrDefault(secondId, 0);
        if (first == second) {
            return Optional.empty();
        }
        return Optional.of(first > second ? firstId : secondId);
    }

    private Map<Long, Integer> loadScores(SportType sport, Set<Long> teamInstanceIds) {
        return switch (sport) {
            case BASKETBALL ->
                basketballRepo.findAllById(teamInstanceIds).stream()
                        .collect(Collectors.toMap(BasketballTeamMetadata::getId, BasketballTeamMetadata::getScore));
            case FOOTBALL ->
                footballRepo.findAllById(teamInstanceIds).stream()
                        .collect(Collectors.toMap(FootballTeamMetadata::getId, FootballTeamMetadata::getScore));
            case BASEBALL ->
                baseballRepo.findAllById(teamInstanceIds).stream()
                        .collect(Collectors.toMap(BaseballTeamMetadata::getId, BaseballTeamMetadata::getScore));
            case TENNIS ->
                tennisRepo.findAllById(teamInstanceIds).stream()
                        .collect(Collectors.toMap(TennisTeamMetadata::getId, TennisTeamMetadata::getSetsWon));
            case VOLLEYBALL ->
                volleyballRepo.findAllById(teamInstanceIds).stream()
                        .collect(Collectors.toMap(VolleyballTeamMetadata::getId, VolleyballTeamMetadata::getSetsWon));
            case PICKLEBALL ->
                pickleballRepo.findAllById(teamInstanceIds).stream()
                        .collect(Collectors.toMap(PickleballTeamMetadata::getId, PickleballTeamMetadata::getGamesWon));
            // SOFTBALL and SWIM are declared in SportType but have no *TeamMetadata class yet.
            // Return empty so the game degrades to "no winner determinable" downstream — same
            // surface as a game where scores haven't been entered.
            case SOFTBALL, SWIM -> Map.of();
        };
    }
}
