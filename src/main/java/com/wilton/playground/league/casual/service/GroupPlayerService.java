package com.wilton.playground.league.casual.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.casual.domain.GroupPlayer;
import com.wilton.playground.league.casual.service.dto.CreateGroupPlaceholderPlayerRequest;
import com.wilton.playground.league.casual.service.dto.UpdateGroupPlaceholderPlayerRequest;
import com.wilton.playground.league.shared.domain.PlayerStatus;
import org.springframework.data.domain.Window;

public interface GroupPlayerService {

    GroupPlayer createPlaceholderPlayer(CreateGroupPlaceholderPlayerRequest request, PlaygroundPrincipal principal);

    GroupPlayer updatePlaceholderPlayer(UpdateGroupPlaceholderPlayerRequest request, PlaygroundPrincipal principal);

    void deletePlaceholderPlayer(Long playerId, PlaygroundPrincipal principal);

    GroupPlayer removeGroupPlayer(Long playerId, PlaygroundPrincipal principal);

    Window<GroupPlayer> findPlayers(Long groupId, PlayerStatus status, Scrollable scrollable);
}
