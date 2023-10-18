package com.wilton.playground.game.configuration;

import com.wilton.playground.game.state.action.FinishGameAction;
import com.wilton.playground.game.state.action.StartGameAction;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.statemachine.config.EnableStateMachineFactory;
import org.springframework.statemachine.config.StateMachineConfigurerAdapter;
import org.springframework.statemachine.config.builders.StateMachineStateConfigurer;
import org.springframework.statemachine.config.builders.StateMachineTransitionConfigurer;

import java.util.EnumSet;

import static com.wilton.playground.common.game.GameStateConstants.GameEvent;
import static com.wilton.playground.common.game.GameStateConstants.GameState;

@EnableStateMachineFactory
@Configuration
public class GameStateMachineConfiguration extends StateMachineConfigurerAdapter<GameState, GameEvent> {
    private final StartGameAction startGameAction;
    private final FinishGameAction finishGameAction;

    @Autowired
    public GameStateMachineConfiguration(StartGameAction startGameAction, FinishGameAction finishGameAction) {
        this.startGameAction = startGameAction;
        this.finishGameAction = finishGameAction;
    }

    @Override
    public void configure(StateMachineStateConfigurer<GameState, GameEvent> states) throws Exception {
        states.withStates()
                .initial(GameState.PENDING)
                .states(EnumSet.allOf(GameState.class))
                .end(GameState.COMPLETE);
    }

    @Override
    public void configure(StateMachineTransitionConfigurer<GameState, GameEvent> transitions) throws Exception {
        transitions
                .withExternal()
                .source(GameState.PENDING)
                .target(GameState.LIVE)
                .event(GameEvent.START)
                .action(startGameAction)
                .and()
                .withExternal()
                .source(GameState.LIVE)
                .target(GameState.COMPLETE)
                .event(GameEvent.FINISH)
                .action(finishGameAction);
    }
}
