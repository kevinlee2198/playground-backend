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

    Set<Long> findSeriesIdsOfRegular(Collection<Long> seriesIds, PlaygroundPrincipal principal);

    /** In the order they became regulars. Only of the series the caller administers. */
    Map<Long, List<Membership>> findRegulars(Collection<Long> seriesIds, PlaygroundPrincipal principal);
}
