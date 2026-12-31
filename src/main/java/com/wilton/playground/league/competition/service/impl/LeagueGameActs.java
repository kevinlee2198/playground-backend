package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.common.exception.GameNotFoundException;
import com.wilton.playground.common.exception.GameReadOnlyException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.service.GameAction;
import com.wilton.playground.core.service.GameActions;
import com.wilton.playground.core.service.GameQuestion;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.LockedGame;
import com.wilton.playground.league.exception.InsufficientLeagueRoleException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import java.util.Set;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

@Component
class LeagueGameActs {

    private final GameWriteGate gameWriteGate;
    private final LeagueGameReadGate leagueGameReadGate;
    private final GameActions gameActions;

    @Autowired
    LeagueGameActs(GameWriteGate gameWriteGate, LeagueGameReadGate leagueGameReadGate, GameActions gameActions) {
        this.gameWriteGate = gameWriteGate;
        this.leagueGameReadGate = leagueGameReadGate;
        this.gameActions = gameActions;
    }

    void requireReporterBeforeTheLock(Long gameId, PlaygroundPrincipal principal) {
        try {
            gameActions.requireReporterBeforeTheLock(gameId, principal);
        } catch (AccessDeniedException e) {
            Game game = leagueGameReadGate.requireReadableLeagueGame(gameId, principal);
            throw roleMissingFor(GameAction.REPORT_RESULT, game);
        }
    }

    LockedGame lockForWrite(Long gameId, PlaygroundPrincipal principal) {
        LockedGame locked = gameWriteGate.lockForWrite(gameId).orElseThrow(GameNotFoundException::new);
        leagueGameReadGate.requireReadableLeagueGame(gameId, principal);
        return locked;
    }

    void require(
            GameAction action, LockedGame locked, PlaygroundPrincipal principal, Supplier<RuntimeException> whyNotNow) {
        Game game = locked.game();
        try {
            gameActions.require(Set.of(GameQuestion.ofGame(game.getId(), action)), locked, principal);
        } catch (AccessDeniedException e) {
            throw roleMissingFor(action, game);
        } catch (GameReadOnlyException e) {
            throw new LeagueArchivedException(game.getLeagueId());
        } catch (WrongStateException e) {
            throw whyNotNow.get();
        }
    }

    private static InsufficientLeagueRoleException roleMissingFor(GameAction action, Game game) {
        return new InsufficientLeagueRoleException(game.getLeagueId(), "one that may " + action);
    }
}
