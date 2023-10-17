package com.wilton.playground.game.configuration;

import com.wilton.playground.common.game.GameStateConstants;
import com.wilton.playground.game.state.FinishGameAction;
import com.wilton.playground.game.state.StartGameAction;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.statemachine.config.EnableStateMachineFactory;
import org.springframework.statemachine.config.StateMachineConfigurerAdapter;
import org.springframework.statemachine.config.builders.StateMachineStateConfigurer;
import org.springframework.statemachine.config.builders.StateMachineTransitionConfigurer;

import java.util.EnumSet;

@EnableStateMachineFactory
@Configuration
public class GameStateMachineConfiguration extends StateMachineConfigurerAdapter<GameStateConstants.GameState, GameStateConstants.GameEvent> {
    private final StartGameAction startGameAction;
    private final FinishGameAction finishGameAction;

    @Autowired
    public GameStateMachineConfiguration(StartGameAction startGameAction, FinishGameAction finishGameAction) {
        this.startGameAction = startGameAction;
        this.finishGameAction = finishGameAction;
    }

    @Override
    public void configure(StateMachineStateConfigurer<GameStateConstants.GameState, GameStateConstants.GameEvent> states) throws Exception {
        states.withStates()
                .initial(GameStateConstants.GameState.PENDING)
                .states(EnumSet.allOf(GameStateConstants.GameState.class))
                .end(GameStateConstants.GameState.COMPLETE);
    }

    @Override
    public void configure(StateMachineTransitionConfigurer<GameStateConstants.GameState, GameStateConstants.GameEvent> transitions) throws Exception {
        transitions
                .withExternal()
                .source(GameStateConstants.GameState.PENDING)
                .target(GameStateConstants.GameState.LIVE)
                .event(GameStateConstants.GameEvent.START)
                .action(startGameAction)
                .and()
                .withExternal()
                .source(GameStateConstants.GameState.LIVE)
                .target(GameStateConstants.GameState.COMPLETE)
                .event(GameStateConstants.GameEvent.FINISH)
                .action(finishGameAction);
    }
}
