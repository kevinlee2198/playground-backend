package com.wilton.playground.statistic.service.impl;

import static com.wilton.playground.common.util.ArgumentValueUtil.callIfNotOmitted;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.repository.AdvisoryLock;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameParticipantUserIdResolver;
import com.wilton.playground.core.service.GameResultPresence;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.statistic.domain.tennis.TennisStats;
import com.wilton.playground.statistic.repository.TennisStatsRepository;
import com.wilton.playground.statistic.service.TennisStatsService;
import com.wilton.playground.statistic.service.dto.StatisticEntityId;
import com.wilton.playground.statistic.service.dto.TennisStatsSaveRequest;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class TennisStatsServiceImpl extends AbstractStatisticService<TennisStats, TennisStatsSaveRequest>
        implements TennisStatsService {
    private static final String TENNIS_STATS_RESOURCE_NAME = "tennis-stats";

    private final TennisStatsRepository tennisStatsRepository;

    @PersistenceContext
    private EntityManager entityManager;

    @Autowired
    TennisStatsServiceImpl(
            TennisStatsRepository tennisStatsRepository,
            GameService gameService,
            GameParticipantService gameParticipantService,
            PlaygroundUserRepository playgroundUserRepository,
            PermissionService permissionService,
            GameParticipantUserIdResolver gameParticipantUserIdResolver,
            GameOwnershipResolver gameOwnershipResolver,
            GamePermissionPrincipals gamePermissionPrincipals,
            GameWriteGate gameWriteGate,
            GameResultPresence gameResultPresence,
            AdvisoryLock advisoryLock) {
        super(
                TENNIS_STATS_RESOURCE_NAME,
                SportType.TENNIS,
                gameService,
                gameParticipantService,
                playgroundUserRepository,
                permissionService,
                gameParticipantUserIdResolver,
                gameOwnershipResolver,
                gamePermissionPrincipals,
                gameWriteGate,
                gameResultPresence,
                advisoryLock,
                "stats");
        this.tennisStatsRepository = tennisStatsRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public Window<TennisStats> getStats(
            Set<Long> gameIds,
            Set<Long> userIds,
            Scrollable scrollable,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext,
            Set<Long> linkGrantedGameIds) {
        return super.getStatistics(gameIds, userIds, scrollable, principal, blockedUserContext, linkGrantedGameIds);
    }

    @Override
    @Transactional
    public TennisStats saveStats(
            TennisStatsSaveRequest request, PlaygroundPrincipal principal, BlockedUserContext blockedUserContext) {
        return tennisStatsRepository.save(super.convertSaveRequestToEntity(request, principal, blockedUserContext));
    }

    @Override
    @Transactional
    public List<TennisStats> saveStatsBulk(
            Collection<TennisStatsSaveRequest> requests,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        List<TennisStats> toSave = super.convertSaveRequestsToEntities(requests, principal, blockedUserContext);
        return tennisStatsRepository.saveAll(toSave);
    }

    @Override
    @Transactional
    public List<TennisStats> deleteStats(Set<Long> gameIds, Set<Long> userIds, PlaygroundPrincipal principal) {
        return super.deleteStatistics(gameIds, userIds, principal);
    }

    @Override
    protected List<TennisStats> findAllByGameAndUserIdPairs(Set<StatisticEntityId> idsToFind) {
        Specification<TennisStats> spec = gameAndUserPairSpec(idsToFind);
        return tennisStatsRepository.findAll(spec);
    }

    @Override
    protected TennisStats createNewStatisticEntity(TennisStatsSaveRequest req, Game game, PlaygroundUser user) {
        TennisStats stats = new TennisStats();
        stats.setUser(user);
        stats.setGame(game);
        stats.setAces(req.getAces().value());
        stats.setDoubleFaults(req.getDoubleFaults().value());
        stats.setFirstServesIn(req.getFirstServesIn().value());
        stats.setFirstServeAttempts(req.getFirstServeAttempts().value());
        stats.setFirstServePointsWon(req.getFirstServePointsWon().value());
        stats.setFirstServePointsPlayed(req.getFirstServePointsPlayed().value());
        stats.setSecondServePointsWon(req.getSecondServePointsWon().value());
        stats.setSecondServePointsPlayed(req.getSecondServePointsPlayed().value());
        stats.setBreakPointsConverted(req.getBreakPointsConverted().value());
        stats.setBreakPointOpportunities(req.getBreakPointOpportunities().value());
        stats.setBreakPointsSaved(req.getBreakPointsSaved().value());
        stats.setBreakPointsFaced(req.getBreakPointsFaced().value());
        stats.setReturnPointsWon(req.getReturnPointsWon().value());
        stats.setReturnPointsPlayed(req.getReturnPointsPlayed().value());
        stats.setWinners(req.getWinners().value());
        stats.setUnforcedErrors(req.getUnforcedErrors().value());
        stats.setTotalPointsWon(req.getTotalPointsWon().value());
        return stats;
    }

    @Override
    protected TennisStats updateStatisticEntity(TennisStats entity, TennisStatsSaveRequest req) {
        callIfNotOmitted(req.getAces(), entity::setAces);
        callIfNotOmitted(req.getDoubleFaults(), entity::setDoubleFaults);
        callIfNotOmitted(req.getFirstServesIn(), entity::setFirstServesIn);
        callIfNotOmitted(req.getFirstServeAttempts(), entity::setFirstServeAttempts);
        callIfNotOmitted(req.getFirstServePointsWon(), entity::setFirstServePointsWon);
        callIfNotOmitted(req.getFirstServePointsPlayed(), entity::setFirstServePointsPlayed);
        callIfNotOmitted(req.getSecondServePointsWon(), entity::setSecondServePointsWon);
        callIfNotOmitted(req.getSecondServePointsPlayed(), entity::setSecondServePointsPlayed);
        callIfNotOmitted(req.getBreakPointsConverted(), entity::setBreakPointsConverted);
        callIfNotOmitted(req.getBreakPointOpportunities(), entity::setBreakPointOpportunities);
        callIfNotOmitted(req.getBreakPointsSaved(), entity::setBreakPointsSaved);
        callIfNotOmitted(req.getBreakPointsFaced(), entity::setBreakPointsFaced);
        callIfNotOmitted(req.getReturnPointsWon(), entity::setReturnPointsWon);
        callIfNotOmitted(req.getReturnPointsPlayed(), entity::setReturnPointsPlayed);
        callIfNotOmitted(req.getWinners(), entity::setWinners);
        callIfNotOmitted(req.getUnforcedErrors(), entity::setUnforcedErrors);
        callIfNotOmitted(req.getTotalPointsWon(), entity::setTotalPointsWon);
        return entity;
    }

    @Override
    protected void deleteEntities(List<Long> ids) {
        tennisStatsRepository.deleteAllByIdInBatch(ids);
        tennisStatsRepository.flush();
        entityManager.clear();
    }

    @Override
    protected JpaSpecificationExecutor<TennisStats> getSpecificationExecutor() {
        return tennisStatsRepository;
    }
}
