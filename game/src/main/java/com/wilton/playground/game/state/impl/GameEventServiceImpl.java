package com.wilton.playground.game.state.impl;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.game.GameStateConstants;
import com.wilton.playground.game.domain.Game;
import com.wilton.playground.game.repository.GameRepository;
import com.wilton.playground.game.state.GameEventService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.messaging.Message;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.statemachine.StateMachine;
import org.springframework.statemachine.config.StateMachineFactory;
import org.springframework.statemachine.support.DefaultStateMachineContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GameEventServiceImpl implements GameEventService {
    public static final String GAME_ID_HEADER = "game_id";

    private final GameRepository gameRepository;
    private final StateMachineFactory<GameStateConstants.GameState, GameStateConstants.GameEvent> stateMachineFactory;

    @Autowired
    public GameEventServiceImpl(GameRepository gameRepository, StateMachineFactory<GameStateConstants.GameState, GameStateConstants.GameEvent> stateMachineFactory) {
        this.gameRepository = gameRepository;
        this.stateMachineFactory = stateMachineFactory;
    }

    @Override
    @Transactional
    public boolean triggerEvent(Long gameId, GameStateConstants.GameEvent gameEvent) {
        StateMachine<GameStateConstants.GameState, GameStateConstants.GameEvent> stateMachine = buildStateMachine(gameId);
        return sendEvent(gameId, stateMachine, gameEvent);
    }

    private boolean sendEvent(Long gameId, StateMachine<GameStateConstants.GameState, GameStateConstants.GameEvent> stateMachine, GameStateConstants.GameEvent gameEvent) {
        Message<GameStateConstants.GameEvent> message =  MessageBuilder.withPayload(gameEvent)
                .build();

        stateMachine.getExtendedState()
                .getVariables()
                .put(GAME_ID_HEADER, gameId);

        return stateMachine.sendEvent(message);
    }

    private StateMachine<GameStateConstants.GameState, GameStateConstants.GameEvent> buildStateMachine(Long gameId) {
        return gameRepository.findById(gameId)
                .map(this::buildStateMachine)
                .orElseThrow(() -> new ResourceNotFoundException("game", "id", gameId));
    }

    private StateMachine<GameStateConstants.GameState, GameStateConstants.GameEvent> buildStateMachine(Game game) {
        StateMachine<GameStateConstants.GameState, GameStateConstants.GameEvent> stateMachine = stateMachineFactory.getStateMachine(game.getId().toString());
        stateMachine.stop();
        stateMachine.getStateMachineAccessor()
                .doWithAllRegions(sma -> sma.resetStateMachine(new DefaultStateMachineContext<>(game.getGameState(), null, null, null)));
        stateMachine.start();
        return stateMachine;
    }
}
