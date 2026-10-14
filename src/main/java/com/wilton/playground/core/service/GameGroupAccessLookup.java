package com.wilton.playground.core.service;

import java.util.Set;

/**
 * Supplies the casual groups a user belongs to, so game authorization can grant group members
 * read access to their group's PRIVATE games and group admins manager rights on them. Defined in
 * core and implemented by the leagues module (which owns group membership), keeping the module
 * dependency pointing league → core.
 */
public interface GameGroupAccessLookup {

    /** Active group memberships of {@code userId}. */
    GroupAccess load(Long userId);

    /**
     * @param memberGroupIds groups where the user is an active member with any role (admins included)
     * @param adminGroupIds groups where the user is an active admin
     */
    record GroupAccess(Set<Long> memberGroupIds, Set<Long> adminGroupIds) {

        public GroupAccess {
            memberGroupIds = Set.copyOf(memberGroupIds);
            adminGroupIds = Set.copyOf(adminGroupIds);
        }
    }
}
