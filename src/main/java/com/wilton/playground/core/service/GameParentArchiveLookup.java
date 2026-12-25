package com.wilton.playground.core.service;

import java.util.Set;

/**
 * Lets core refuse writes on a game whose League or Group (its parent) is archived without depending on the module
 * that owns leagues and groups. Implemented by the league module (OwnerArchiveGate).
 */
public interface GameParentArchiveLookup {

    /**
     * Share-locks every League row in leagueIds, then every Group row in groupIds, each in ascending id order, until
     * the caller's transaction ends, and returns the archived ones, read from the locked rows. A missing row is not
     * archived. Call inside a transaction and before the first game, team-instance or series row lock: an archive
     * locks its parent row first, then its series (a group) and its games. Re-locking a row this transaction already
     * holds is a no-op.
     */
    ArchivedParents lockArchived(Set<Long> leagueIds, Set<Long> groupIds);

    /** The same answer read without locks, so it can be old at once: never for a write that an archive refuses. */
    ArchivedParents archived(Set<Long> leagueIds, Set<Long> groupIds);

    /** The archived ones among the leagues and groups asked about. */
    record ArchivedParents(Set<Long> leagueIds, Set<Long> groupIds) {

        public ArchivedParents {
            leagueIds = Set.copyOf(leagueIds);
            groupIds = Set.copyOf(groupIds);
        }
    }
}
