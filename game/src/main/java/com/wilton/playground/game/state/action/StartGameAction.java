package com.wilton.playground.game.state.action;

import com.cosium.spring.data.jpa.entity.graph.domain2.DynamicEntityGraph;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.game.GameStateConstants.GameEvent;
import com.wilton.playground.common.game.GameStateConstants.GameState;
import com.wilton.playground.domain.game.Game;
import com.wilton.playground.domain.game.Player;
import com.wilton.playground.domain.game.TeamInstance;
import com.wilton.playground.domain.statistic.StatisticEntityId;
import com.wilton.playground.domain.statistic.basketball.BasketballBoxScore;
import com.wilton.playground.game.repository.GameRepository;
import com.wilton.playground.game.repository.TeamInstanceRepository;
import com.wilton.playground.game.state.impl.GameEventServiceImpl;
import com.wilton.playground.game.statistic.repository.BasketballBoxScoreRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.statemachine.StateContext;
import org.springframework.statemachine.action.Action;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

import static java.util.stream.Collectors.toSet;

@Component
public class StartGameAction implements Action<GameState, GameEvent> {
    private final GameRepository gameRepository;
    private final TeamInstanceRepository teamInstanceRepository;
    private final BasketballBoxScoreRepository basketballBoxScoreRepository;

    @Autowired
    public StartGameAction(GameRepository gameRepository, TeamInstanceRepository teamInstanceRepository, BasketballBoxScoreRepository basketballBoxScoreRepository) {
        this.gameRepository = gameRepository;
        this.teamInstanceRepository = teamInstanceRepository;
        this.basketballBoxScoreRepository = basketballBoxScoreRepository;
    }

    @Override
    @Transactional
    public void execute(StateContext<GameState, GameEvent> context) {
        Game game = startGame(context);
        initGameStats(game);
    }

    private Game startGame(StateContext<GameState, GameEvent> context) {
        Long gameId = context.getExtendedState().get(GameEventServiceImpl.GAME_ID_HEADER, Long.class);
        Game game = gameRepository.findById(gameId)
                .orElseThrow(() -> new ResourceNotFoundException("game", "id", gameId));
        game.setGameState(context.getTarget().getId());
        game.setStartDate(Instant.now());
        return gameRepository.save(game);
    }

    private void initGameStats(Game game) {
        Set<Long> teamInstanceIds = game.getTeamInstances().stream().map(TeamInstance::getId).collect(toSet());
        Set<Player> players = teamInstanceRepository.findAllByIdIn(teamInstanceIds, DynamicEntityGraph.loading().addPath("players").build())
                .stream()
                .map(TeamInstance::getPlayers)
                .flatMap(Collection::stream)
                .collect(toSet());

        switch (game.getSportType()) {
            case BASKETBALL -> initBasketballStats(players, game);
            default -> throw new IllegalStateException("Unexpected value: " + game.getSportType());
        }
    }

    private void initBasketballStats(Set<Player> players, Game game) {
        Set<BasketballBoxScore> basketballBoxScores = new HashSet<>();
        for (Player player : players) {
            BasketballBoxScore basketballBoxScore = new BasketballBoxScore();
            StatisticEntityId statisticEntityId = new StatisticEntityId(player.getId(), game.getId());
            basketballBoxScore.setId(statisticEntityId);
            basketballBoxScore.setPlayer(player);
            basketballBoxScore.setGame(game);
            basketballBoxScores.add(basketballBoxScore);
        }

        basketballBoxScoreRepository.saveAll(basketballBoxScores);
    }
}
