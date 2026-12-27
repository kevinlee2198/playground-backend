package com.wilton.playground.league.listener;

import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.league.casual.domain.GroupRole;
import com.wilton.playground.league.casual.event.GroupMembershipChangedEvent;
import com.wilton.playground.league.competition.domain.LeagueRole;
import com.wilton.playground.league.competition.event.LeagueMembershipChangedEvent;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
class LostRoleGameEventsListener {

    private final GameEventPublisher gameEventPublisher;

    @Autowired
    LostRoleGameEventsListener(GameEventPublisher gameEventPublisher) {
        this.gameEventPublisher = gameEventPublisher;
    }

    @EventListener
    public void on(LeagueMembershipChangedEvent event) {
        event.removedUserIds().forEach(gameEventPublisher::pushRoleLost);
        event.roleChanges().stream()
                .filter(change -> change.newRole() != LeagueRole.ADMIN)
                .forEach(change -> gameEventPublisher.pushRoleLost(change.userId()));
    }

    @EventListener
    public void on(GroupMembershipChangedEvent event) {
        event.removedUserIds().forEach(gameEventPublisher::pushRoleLost);
        event.roleChanges().stream()
                .filter(change -> change.newRole() != GroupRole.ADMIN)
                .forEach(change -> gameEventPublisher.pushRoleLost(change.userId()));
    }
}
