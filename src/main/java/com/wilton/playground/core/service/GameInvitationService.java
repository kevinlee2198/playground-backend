package com.wilton.playground.core.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import java.util.List;
import java.util.Set;

public interface GameInvitationService {

    /**
     * @return the ids among these that were not invited, in the order given. Somebody who was asked before and has not
     *     answered yet is not among them.
     */
    List<Long> sendInvitations(Long gameId, List<Long> userIds, PlaygroundPrincipal principal);

    void withdrawInvitations(Long gameId, Set<Long> athleteIds, PlaygroundPrincipal principal);
}
