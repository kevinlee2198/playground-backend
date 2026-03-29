package com.wilton.playground.statistic.service.impl;

import static com.wilton.playground.common.util.ArgumentValueUtil.callIfNotOmitted;

import com.wilton.playground.common.core.SportType;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.repository.PlayerRepository;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameParticipantUserIdResolver;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.statistic.domain.tennis.TennisStatistics;
import com.wilton.playground.statistic.repository.TennisStatisticsRepository;
import com.wilton.playground.statistic.service.TennisStatisticsService;
import com.wilton.playground.statistic.service.dto.StatisticEntityId;
import com.wilton.playground.statistic.service.dto.TennisStatisticsSaveRequest;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.service.BlockedUserContext;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.List;
import java.util.Set;
import org.apache.commons.collections4.CollectionUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TennisStatisticsServiceImpl extends AbstractStatisticService<TennisStatistics, TennisStatisticsSaveRequest>
        implements TennisStatisticsService {
    private static final String TENNIS_STATISTICS_RESOURCE_NAME = "tennis-statistics";

    private final TennisStatisticsRepository tennisStatisticsRepository;

    @PersistenceContext
    private EntityManager entityManager;

    @Autowired
    public TennisStatisticsServiceImpl(
            TennisStatisticsRepository tennisStatisticsRepository,
            GameService gameService,
            GameParticipantService gameParticipantService,
            PlayerRepository playerRepository,
            PermissionService permissionService,
            GameParticipantUserIdResolver gameParticipantUserIdResolver,
            GameOwnershipResolver gameOwnershipResolver) {
        super(
                TENNIS_STATISTICS_RESOURCE_NAME,
                SportType.TENNIS,
                gameService,
                gameParticipantService,
                playerRepository,
                permissionService,
                gameParticipantUserIdResolver,
                gameOwnershipResolver);
        this.tennisStatisticsRepository = tennisStatisticsRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public Window<TennisStatistics> getStatistics(
            Set<Long> gameIds,
            Set<Long> playerIds,
            Scrollable scrollable,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        return super.getStatistics(gameIds, playerIds, scrollable, principal, blockedUserContext);
    }

    @Override
    @Transactional
    public TennisStatistics saveStatistics(
            TennisStatisticsSaveRequest request, PlaygroundPrincipal principal, BlockedUserContext blockedUserContext) {
        List<TennisStatistics> toSave =
                super.convertSaveRequestsToEntities(Set.of(request), principal, blockedUserContext);
        return tennisStatisticsRepository.save(toSave.getFirst());
    }

    @Override
    @Transactional
    public List<TennisStatistics> saveStatisticsBulk(
            Set<TennisStatisticsSaveRequest> requests,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        List<TennisStatistics> toSave = super.convertSaveRequestsToEntities(requests, principal, blockedUserContext);
        return tennisStatisticsRepository.saveAll(toSave);
    }

    @Override
    @Transactional
    public List<TennisStatistics> deleteStatistics(
            Set<Long> gameIds, Set<Long> playerIds, PlaygroundPrincipal principal) {
        return super.deleteStatistics(gameIds, playerIds, principal);
    }

    @Override
    protected List<TennisStatistics> findAllByGameAndPlayerIdPairs(Set<StatisticEntityId> idsToFind) {
        Specification<TennisStatistics> spec = gameAndPlayerPairSpec(idsToFind);
        return tennisStatisticsRepository.findAll(spec);
    }

    @Override
    protected TennisStatistics createNewStatisticEntity(TennisStatisticsSaveRequest req, Game game, Player player) {
        TennisStatistics stats = new TennisStatistics();
        stats.setPlayer(player);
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
        stats.setBreakPointsFaced(req.getBreakPointsFaced().value());
        stats.setReturnPointsWon(req.getReturnPointsWon().value());
        stats.setReturnPointsPlayed(req.getReturnPointsPlayed().value());
        stats.setWinners(req.getWinners().value());
        stats.setUnforcedErrors(req.getUnforcedErrors().value());
        stats.setTotalPointsWon(req.getTotalPointsWon().value());
        return stats;
    }

    @Override
    protected TennisStatistics updateStatisticEntity(TennisStatistics entity, TennisStatisticsSaveRequest req) {
        callIfNotOmitted(req.getAces(), entity::setAces);
        callIfNotOmitted(req.getDoubleFaults(), entity::setDoubleFaults);
        callIfNotOmitted(req.getFirstServesIn(), entity::setFirstServesIn);
        callIfNotOmitted(req.getFirstServeAttempts(), entity::setFirstServeAttempts);
        callIfNotOmitted(req.getFirstServePointsWon(), entity::setFirstServePointsWon);
        callIfNotOmitted(req.getFirstServePointsPlayed(), entity::setFirstServePointsPlayed);
        callIfNotOmitted(req.getSecondServePointsWon(), entity::setSecondServePointsWon);
        callIfNotOmitted(req.getSecondServePointsPlayed(), entity::setSecondServePointsPlayed);
        callIfNotOmitted(req.getBreakPointsConverted(), entity::setBreakPointsConverted);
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
        tennisStatisticsRepository.deleteAllByIdInBatch(ids);
        tennisStatisticsRepository.flush();
        entityManager.clear();
    }

    @Override
    protected JpaSpecificationExecutor<TennisStatistics> getSpecificationExecutor() {
        return tennisStatisticsRepository;
    }

    @Override
    protected Window<TennisStatistics> fetchFromDb(Set<Long> gameIds, Set<Long> playerIds, Scrollable scrollable) {
        if (!CollectionUtils.isEmpty(gameIds) && !CollectionUtils.isEmpty(playerIds)) {
            return tennisStatisticsRepository.findAllByGame_IdInAndPlayer_IdIn(
                    gameIds, playerIds, scrollable.position(), scrollable.limit(), scrollable.sort());
        } else if (CollectionUtils.isEmpty(gameIds)) {
            return tennisStatisticsRepository.findAllByPlayer_IdIn(
                    playerIds, scrollable.position(), scrollable.limit(), scrollable.sort());
        } else {
            return tennisStatisticsRepository.findAllByGame_IdIn(
                    gameIds, scrollable.position(), scrollable.limit(), scrollable.sort());
        }
    }
}
