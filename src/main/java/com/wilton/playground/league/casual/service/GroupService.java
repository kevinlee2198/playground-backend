package com.wilton.playground.league.casual.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.service.dto.GamesOfFilter;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.casual.service.dto.CreateGroupRequest;
import com.wilton.playground.league.casual.service.dto.UpdateGroupRequest;
import com.wilton.playground.league.shared.domain.MembershipRole;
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

    Optional<Group> findReadable(Long groupId, PlaygroundPrincipal principal);

    Group requireById(Long groupId);

    Window<Group> findMyGroups(PlaygroundPrincipal principal, MembershipRole role, Scrollable scrollable);

    List<Group> findAllByIds(Collection<Long> ids);

    Map<Long, Group> findReadableByIds(Collection<Long> ids, PlaygroundPrincipal principal);

    Window<Game> findGamesForGroup(
            Long groupId, GamesOfFilter filter, Scrollable scrollable, PlaygroundPrincipal principal);
}
