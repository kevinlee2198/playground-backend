package com.wilton.playground.core.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.GameRole;
import com.wilton.playground.core.domain.GameMember;
import org.springframework.data.domain.Window;

public interface GameMemberService {
    GameMember addEditor(Long gameId, Long userId, PlaygroundPrincipal principal);

    GameMember removeEditor(Long gameId, Long userId, PlaygroundPrincipal principal);

    GameMember transferOwnership(Long gameId, Long userId, PlaygroundPrincipal principal);

    Window<GameMember> getMembers(Long gameId, Scrollable scrollable);

    GameRole getViewerRole(Long gameId, Long userId);
}
