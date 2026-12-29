package com.wilton.playground.league.casual.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.casual.domain.GroupRole;
import com.wilton.playground.league.casual.service.dto.CreateGroupRequest;
import com.wilton.playground.league.casual.service.dto.UpdateGroupRequest;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.data.domain.Window;

public interface GroupService {

    Group createGroup(CreateGroupRequest request, PlaygroundPrincipal principal);

    Optional<Group> findCreatedGroup(CreateGroupRequest request, PlaygroundPrincipal principal);

    Group updateGroup(UpdateGroupRequest request, PlaygroundPrincipal principal);

    Group archiveGroup(Long groupId, PlaygroundPrincipal principal);

    Optional<Group> resolveByIdOrSlug(String idOrSlug, PlaygroundPrincipal principal);

    Group requireById(Long groupId);

    Window<Group> findMyGroups(PlaygroundPrincipal principal, GroupRole role, Scrollable scrollable);

    List<Group> findAllByIds(Collection<Long> ids);

    Map<Long, Group> findReadableByIds(Collection<Long> ids, PlaygroundPrincipal principal);

    Window<Game> findGamesForGroup(
            Long groupId, GameStatus status, Scrollable scrollable, PlaygroundPrincipal principal);
}
