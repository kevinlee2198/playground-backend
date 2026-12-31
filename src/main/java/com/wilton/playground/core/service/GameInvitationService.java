package com.wilton.playground.core.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import java.util.List;
import java.util.Set;

public interface GameInvitationService {

    List<Long> sendInvitations(Long gameId, List<Long> userIds, PlaygroundPrincipal principal);

    void withdrawInvitations(Long gameId, Set<Long> athleteIds, PlaygroundPrincipal principal);
}
