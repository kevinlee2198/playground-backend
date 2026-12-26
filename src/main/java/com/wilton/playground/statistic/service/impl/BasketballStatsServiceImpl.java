package com.wilton.playground.statistic.service.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.dto.event.BasketballStatsSavedEvent;
import com.wilton.playground.statistic.domain.basketball.BasketballStats;
import com.wilton.playground.statistic.repository.BasketballStatsRepository;
import com.wilton.playground.statistic.service.BasketballStatsService;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class BasketballStatsServiceImpl extends AbstractStatisticService<BasketballStats> implements BasketballStatsService {

    private final GameEventPublisher gameEventPublisher;

    @Autowired
    BasketballStatsServiceImpl(
            BasketballStatsRepository repository,
            StatisticSaver statisticSaver,
            PermissionService permissionService,
            GamePermissionPrincipals gamePermissionPrincipals,
            GameEventPublisher gameEventPublisher) {
        super(
                new StatisticCategory<>("basketball-stats", StatCategory.BASKETBALL, BasketballStats.SHEET, repository),
                statisticSaver,
                permissionService,
                gamePermissionPrincipals);
        this.gameEventPublisher = gameEventPublisher;
    }

    @Override
    @Transactional(readOnly = true)
    public List<BasketballStats> getStatsByIds(
            List<Long> statisticIds, PlaygroundPrincipal principal, BlockedUserContext blockedUserContext) {
        return visibleStats(
                        (root, _, _) -> root.get("id").in(statisticIds),
                        Scrollable.ofSize(statisticIds.size()),
                        principal,
                        blockedUserContext,
                        Set.of())
                .getContent();
    }

    @Override
    protected void onSaved(List<BasketballStats> rows) {
        Long gameId = rows.getFirst().getGame().getId();
        List<Long> statisticIds = rows.stream().map(BasketballStats::getId).toList();
        gameEventPublisher.publishAfterCommit(new BasketballStatsSavedEvent(gameId, Instant.now(), statisticIds));
    }
}
