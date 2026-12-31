package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.service.GameAction;
import com.wilton.playground.core.service.GameActions;
import com.wilton.playground.core.service.GameQuestion;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.GroupGameAdmission;
import com.wilton.playground.core.service.LockedGame;
import java.util.Objects;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
class GroupGames {

    private final GroupGameAdmission groupGameAdmission;
    private final GameWriteGate gameWriteGate;
    private final GameActions gameActions;
    private final GameAnswers gameAnswers;

    @Autowired
    GroupGames(
            GroupGameAdmission groupGameAdmission,
            GameWriteGate gameWriteGate,
            GameActions gameActions,
            GameAnswers gameAnswers) {
        this.groupGameAdmission = groupGameAdmission;
        this.gameWriteGate = gameWriteGate;
        this.gameActions = gameActions;
        this.gameAnswers = gameAnswers;
    }

    void requireMayAddTo(Long groupId, PlaygroundPrincipal principal) {
        if (groupId != null) {
            groupGameAdmission.requireMayAddGame(groupId, principal);
        }
    }

    void requireMayOpenToOthers(Game newGame, PlaygroundPrincipal principal) {
        if (newGame.getGroupId() != null && newGame.getVisibility() != GameVisibility.PRIVATE) {
            LockedGame locked = gameWriteGate.lockForWrite(newGame.getId()).orElseThrow();
            gameActions.require(
                    Set.of(GameQuestion.ofGame(newGame.getId(), GameAction.SET_VISIBILITY)), locked, principal);
        }
    }

    void requireMayMove(LockedGame locked, Long groupId, PlaygroundPrincipal principal) {
        Game game = locked.game();
        if (Objects.equals(game.getGroupId(), groupId)) {
            return;
        }
        gameActions.require(Set.of(GameQuestion.ofGame(game.getId(), GameAction.CHANGE_GROUP)), locked, principal);
        if (groupId != null && game.getGroupId() != null) {
            throw new WrongStateException();
        }
        requireMayAddTo(groupId, principal);
    }

    void move(Game game, Long groupId) {
        if (groupId == null && game.getGroupId() != null) {
            gameAnswers.forgetMembersWhoCannotCome(game);
        }
        game.setGroupId(groupId);
        if (groupId != null && game.getVisibility() == GameVisibility.PROTECTED) {
            game.setVisibility(GameVisibility.PRIVATE);
        }
    }
}
