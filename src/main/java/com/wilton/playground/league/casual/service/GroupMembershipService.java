package com.wilton.playground.league.casual.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.casual.domain.GroupMembership;
import com.wilton.playground.league.casual.domain.GroupRole;
import java.util.Collection;
import java.util.Map;
import org.springframework.data.domain.Window;

public interface GroupMembershipService {

    /**
     * Invitation-acceptance path (via {@code GroupMembershipFacade}) and the authorized {@link
     * #addMember} path both funnel through here. Returns the existing active membership when one
     * exists, otherwise inserts a new row (create-or-return-active — departed rows are left as
     * history; the partial unique index permits multiple departed rows per user). Emits {@code
     * GroupMembershipChangedEvent} with a single {@code added} entry on insert.
     *
     * <p><b>Performs no authorization</b> — the invitee accepting their own invitation is not a
     * group admin. Callers adding a member on someone else's behalf must use {@link #addMember},
     * which gates on the Cerbos {@code add} rule first.
     */
    GroupMembership createOrReactivate(Long groupId, Long userId, GroupRole role, Long invitedById);

    /**
     * Admin "direct add" path behind the {@code addGroupMember} mutation. Authorizes the caller as
     * a group admin (Cerbos {@code add} on {@code group_membership}) before delegating to {@link
     * #createOrReactivate}. Distinct from {@code createOrReactivate} so the invitation-accept flow
     * (self-join via token) keeps bypassing the admin check.
     */
    GroupMembership addMember(Long groupId, Long userId, GroupRole role, PlaygroundPrincipal principal);

    GroupMembership promoteToGroupAdmin(Long groupId, Long userId, PlaygroundPrincipal principal);

    /**
     * Authorizes the caller (Cerbos {@code demote}) <b>before</b> the sole-admin count check, so a
     * non-admin cannot probe admin cardinality via the {@code LastAdminError} branch.
     */
    GroupMembership demoteFromGroupAdmin(Long groupId, Long userId, PlaygroundPrincipal principal);

    GroupMembership removeGroupMember(Long groupId, Long userId, PlaygroundPrincipal principal);

    GroupMembership leaveGroup(Long groupId, PlaygroundPrincipal principal);

    /** Paginated member roster filtered by role + active/departed state. */
    Window<GroupMembership> findMembers(Long groupId, GroupRole role, MembershipState state, Scrollable scrollable);

    /**
     * Batch lookup: for each group id, return the current principal's active membership row (if
     * any). Returns a map keyed by groupId.
     */
    Map<Long, GroupMembership> findActiveForUserByGroups(Collection<Long> groupIds, Long userId);

    enum MembershipState {
        ACTIVE,
        DEPARTED
    }
}
