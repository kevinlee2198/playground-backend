package com.wilton.playground.game.state.action;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.game.domain.Game;
import com.wilton.playground.game.repository.GameRepository;
import com.wilton.playground.game.state.impl.GameEventServiceImpl;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.statemachine.StateContext;
import org.springframework.statemachine.action.Action;
import org.springframework.stereotype.Component;

import java.time.Instant;

import static com.wilton.playground.common.game.GameStateConstants.GameEvent;
import static com.wilton.playground.common.game.GameStateConstants.GameState;

@Component
public class StartGameAction implements Action<GameState, GameEvent> {
    private final GameRepository gameRepository;

    @Autowired
    public StartGameAction(GameRepository gameRepository) {
        this.gameRepository = gameRepository;
    }

    @Override
    public void execute(StateContext<GameState, GameEvent> context) {
        Long gameId = context.getExtendedState().get(GameEventServiceImpl.GAME_ID_HEADER, Long.class);
        Game game = gameRepository.findById(gameId)
                .orElseThrow(() -> new ResourceNotFoundException("game", "id", gameId));
        game.setGameState(context.getTarget().getId());
        game.setStartDate(Instant.now());
        gameRepository.save(game);
    }
}
