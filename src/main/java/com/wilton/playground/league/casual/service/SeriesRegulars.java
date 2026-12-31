package com.wilton.playground.league.casual.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.shared.domain.Membership;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Who is always in: they have a place in every game of a series until they say otherwise. */
public interface SeriesRegulars {

    /** @param memberId whose regular place an administrator ends, or null for the caller's own */
    GameSeries setAlwaysIn(Long seriesId, boolean alwaysIn, Long memberId, PlaygroundPrincipal principal);

    /**
     * Ends always in for somebody who goes, in every series of the group, and takes them off its games ahead. Runs inside
     * the caller's transaction, which holds the lock on the group and has changed nothing yet.
     */
    void leaveGroup(Long groupId, Long userId);

    /**
     * Ends always in for an account that is closed, each series in a transaction of its own, and takes it off all its
     * games ahead. It stays a member of its groups; if it is opened again, it answers anew.
     */
    void closeAccount(Long userId);

    Set<Long> findSeriesIdsOfRegular(Collection<Long> seriesIds, PlaygroundPrincipal principal);

    /** In the order they became regulars. Only of the series the caller administers. */
    Map<Long, List<Membership>> findRegulars(Collection<Long> seriesIds, PlaygroundPrincipal principal);
}
