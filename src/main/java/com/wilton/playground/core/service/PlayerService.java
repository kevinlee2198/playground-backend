package com.wilton.playground.core.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.service.dto.UpdatePlayerRequest;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Window;

public interface PlayerService {
    Optional<Player> getPlayer(Long id, PlaygroundPrincipal principal);

    Player getPlayerStrict(Long id, PlaygroundPrincipal principal) throws ResourceNotFoundException;

    Window<Player> getPlayers(Set<Long> ids, Scrollable scrollable, PlaygroundPrincipal principal);

    Window<Player> getPlayersForUsers(Set<String> userIds, Scrollable scrollable, PlaygroundPrincipal principal);

    Player updatePlayer(UpdatePlayerRequest request, PlaygroundPrincipal principal);
}
