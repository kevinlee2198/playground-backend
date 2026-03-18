package com.wilton.playground.core.service;

import com.wilton.playground.common.core.GameInvitationStatus;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.core.domain.GameInvitation;
import com.wilton.playground.core.service.dto.SendGameInvitationsServiceResult;
import com.wilton.playground.user.PlaygroundPrincipal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.data.domain.Window;

public interface GameInvitationService {

    GameInvitation sendInvitation(Long gameId, String inviteeUserId, PlaygroundPrincipal principal);

    SendGameInvitationsServiceResult sendInvitations(
            Long gameId, List<String> inviteeUserIds, PlaygroundPrincipal principal);

    GameInvitation acceptInvitation(Long invitationId, PlaygroundPrincipal principal);

    void declineInvitation(Long invitationId, PlaygroundPrincipal principal);

    GameInvitation cancelInvitation(Long invitationId, PlaygroundPrincipal principal);

    Window<GameInvitation> getGameInvitations(Long gameId, GameInvitationStatus status, Scrollable scrollable);

    GameInvitation getViewerInvitation(Long gameId, String userId);

    Map<Long, GameInvitation> getViewerInvitationsByGameIds(Set<Long> gameIds, String userId);

    List<GameInvitation> getInvitationsByIds(Set<Long> ids);
}
