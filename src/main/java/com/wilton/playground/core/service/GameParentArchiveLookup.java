package com.wilton.playground.core.service;

import java.util.Set;

/**
 * Lets core refuse writes on a game whose League (its parent) is archived without depending on the module that
 * owns leagues. Implemented by the league module (OwnerArchiveGate).
 */
public interface GameParentArchiveLookup {

    /**
     * Share-locks every League row in leagueIds, in ascending id order, until the caller's transaction ends, and
     * returns the archived ones, read from the locked rows. A missing row is not archived. A game of a group is
     * never refused: groupIds are not locked and none is reported archived. Call inside a transaction and before
     * the first game or team-instance row lock: an archive locks its league row first and its games after.
     * Re-locking a row this transaction already holds is a no-op.
     */
    ArchivedParents lockArchived(Set<Long> leagueIds, Set<Long> groupIds);

    /** The same answer read without locks: for display (GameViewerCan) only, never for a write decision. */
    ArchivedParents archived(Set<Long> leagueIds, Set<Long> groupIds);

    /** The archived ones among the leagues and groups asked about. */
    record ArchivedParents(Set<Long> leagueIds, Set<Long> groupIds) {

        public ArchivedParents {
            leagueIds = Set.copyOf(leagueIds);
            groupIds = Set.copyOf(groupIds);
        }
    }
}
