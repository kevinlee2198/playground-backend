package com.wilton.playground.league.casual.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.shared.domain.Membership;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

public interface SeriesRegulars {

    GameSeries setAlwaysIn(Long seriesId, boolean alwaysIn, Long memberId, PlaygroundPrincipal principal);

    void leaveGroup(Long groupId, Long userId);

    void closeAccount(Long userId);

    Set<Long> findSeriesIdsOfRegular(Collection<Long> seriesIds, PlaygroundPrincipal principal);

    Map<Long, List<Membership>> findRegulars(Collection<Long> seriesIds, PlaygroundPrincipal principal);
}
