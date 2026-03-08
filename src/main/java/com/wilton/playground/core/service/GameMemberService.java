package com.wilton.playground.core.service;

import com.wilton.playground.common.core.GameRole;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.core.domain.GameMember;
import com.wilton.playground.user.PlaygroundPrincipal;
import java.util.Map;
import java.util.Set;
import org.springframework.data.domain.Window;

public interface GameMemberService {
    GameMember addEditor(Long gameId, String userId, PlaygroundPrincipal principal);

    GameMember removeEditor(Long gameId, String userId, PlaygroundPrincipal principal);

    GameMember transferOwnership(Long gameId, String userId, PlaygroundPrincipal principal);

    Window<GameMember> getMembers(Long gameId, Scrollable scrollable, PlaygroundPrincipal principal);

    GameRole getViewerRole(Long gameId, String userId);

    /**
     * Batch lookup for @BatchMapping — returns the viewer's role per game ID.
     * Uses a single query via GameMemberRepository.findByGameIdInAndUserId().
     */
    Map<Long, GameRole> getMembersByGameIds(Set<Long> gameIds, String userId);
}
