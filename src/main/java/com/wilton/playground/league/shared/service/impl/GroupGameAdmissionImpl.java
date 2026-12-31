package com.wilton.playground.league.shared.service.impl;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.service.GroupGameAdmission;
import com.wilton.playground.league.shared.security.OwnerArchiveGate;
import com.wilton.playground.league.shared.service.CommunityActions;
import com.wilton.playground.league.shared.service.CommunityQuestion;
import com.wilton.playground.league.shared.service.GroupAction;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
class GroupGameAdmissionImpl implements GroupGameAdmission {

    private final OwnerArchiveGate ownerArchiveGate;
    private final CommunityActions communityActions;

    @Autowired
    GroupGameAdmissionImpl(OwnerArchiveGate ownerArchiveGate, CommunityActions communityActions) {
        this.ownerArchiveGate = ownerArchiveGate;
        this.communityActions = communityActions;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void requireMayAddGame(Long groupId, PlaygroundPrincipal principal) {
        boolean archived = ownerArchiveGate.lockArchived(groupId);
        CommunityQuestion question = new CommunityQuestion(groupId, GroupAction.ADD_GAME);
        if (archived || !communityActions.can(Set.of(question), principal).get(question)) {
            throw new AccessDeniedException("The caller may not add a game to this group");
        }
    }
}
