package com.wilton.playground.league.listener;

import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.league.shared.domain.MembershipRole;
import com.wilton.playground.league.shared.event.MembershipChanged;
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
    public void on(MembershipChanged event) {
        if (!event.joined() && event.roleNow() != MembershipRole.ADMIN) {
            gameEventPublisher.pushRoleLost(event.userId());
        }
    }
}
