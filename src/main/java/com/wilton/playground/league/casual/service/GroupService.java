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

    /**
     * Atomic creation: Group row inserted → CasualGroupChatRoom provisioned → creator added as
     * group admin and chat-room admin → {@code GroupCreatedEvent} published. Any step failing
     * rolls the whole transaction back.
     */
    Group createGroup(CreateGroupRequest request, PlaygroundPrincipal principal);

    /**
     * Refused with {@code GroupArchivedException} once archived, after the update check and before the
     * version check.
     */
    Group updateGroup(UpdateGroupRequest request, PlaygroundPrincipal principal);

    /**
     * Archives the group and, in the same transaction, cascades every {@code ACTIVE} {@code GameSeries} in it to
     * {@code ENDED} (requirements §3.9), revokes its pending invitations and active invite links and cancels its
     * upcoming games: every SCHEDULED game starting after the archive's instant. The cancels notify nobody. An
     * already archived group is returned unchanged, with nothing ended, revoked or cancelled.
     */
    Group archiveGroup(Long groupId, PlaygroundPrincipal principal);

    /**
     * Resolves by numeric id or by globally unique slug. Groups are UNLISTED-only, so reads are
     * member-only: the caller is checked against the {@code group.read} Cerbos rule and non-members
     * get empty (treat as 404) — design §12.4.
     */
    Optional<Group> resolveByIdOrSlug(String idOrSlug, PlaygroundPrincipal principal);

    Group requireById(Long groupId);

    /** Groups where the current principal has an active membership. */
    Window<Group> findMyGroups(PlaygroundPrincipal principal, GroupRole role, Scrollable scrollable);

    /** Batch lookup for field resolvers. No auth filter — callers resolve from already-authorized parents. */
    List<Group> findAllByIds(Collection<Long> ids);

    /**
     * Batch lookup with a live member {@code read} check per group, keyed by id — for resolvers whose
     * parent (e.g. a {@code Game}) does not imply group membership.
     */
    Map<Long, Group> findReadableByIds(Collection<Long> ids, PlaygroundPrincipal principal);

    /** {@code Group.games}: a live member {@code read} check; non-members get an empty window. */
    Window<Game> findGamesForGroup(
            Long groupId, GameStatus status, Scrollable scrollable, PlaygroundPrincipal principal);
}
