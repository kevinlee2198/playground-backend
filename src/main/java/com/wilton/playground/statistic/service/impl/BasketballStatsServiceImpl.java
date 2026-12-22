package com.wilton.playground.statistic.service.impl;

import static com.wilton.playground.common.util.ArgumentValueUtil.callIfNotOmitted;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameParticipantUserIdResolver;
import com.wilton.playground.core.service.GameResultPresence;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.dto.event.BasketballStatsSavedEvent;
import com.wilton.playground.statistic.domain.basketball.BasketballStats;
import com.wilton.playground.statistic.domain.basketball.GenericShotGroup;
import com.wilton.playground.statistic.repository.BasketballStatsRepository;
import com.wilton.playground.statistic.service.BasketballStatsService;
import com.wilton.playground.statistic.service.dto.BasketballStatsSaveRequest;
import com.wilton.playground.statistic.service.dto.StatisticEntityId;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class BasketballStatsServiceImpl extends AbstractStatisticService<BasketballStats, BasketballStatsSaveRequest>
        implements BasketballStatsService {
    private static final String BASKETBALL_STATS_RESOURCE_NAME = "basketball-stats";

    private final BasketballStatsRepository basketballStatsRepository;
    private final GameEventPublisher gameEventPublisher;

    @PersistenceContext
    private EntityManager entityManager;

    @Autowired
    public BasketballStatsServiceImpl(
            BasketballStatsRepository basketballStatsRepository,
            GameService gameService,
            GameParticipantService gameParticipantService,
            PlaygroundUserRepository playgroundUserRepository,
            GameEventPublisher gameEventPublisher,
            PermissionService permissionService,
            GameParticipantUserIdResolver gameParticipantUserIdResolver,
            GameOwnershipResolver gameOwnershipResolver,
            GamePermissionPrincipals gamePermissionPrincipals,
            GameWriteGate gameWriteGate,
            GameResultPresence gameResultPresence) {
        super(
                BASKETBALL_STATS_RESOURCE_NAME,
                SportType.BASKETBALL,
                gameService,
                gameParticipantService,
                playgroundUserRepository,
                permissionService,
                gameParticipantUserIdResolver,
                gameOwnershipResolver,
                gamePermissionPrincipals,
                gameWriteGate,
                gameResultPresence);
        this.basketballStatsRepository = basketballStatsRepository;
        this.gameEventPublisher = gameEventPublisher;
    }

    @Override
    @Transactional(readOnly = true)
    public Window<BasketballStats> getStats(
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
    public BasketballStats saveStats(
            BasketballStatsSaveRequest request, PlaygroundPrincipal principal, BlockedUserContext blockedUserContext) {
        List<BasketballStats> statsToSave =
                super.convertSaveRequestsToEntities(Set.of(request), principal, blockedUserContext);
        BasketballStats stats = basketballStatsRepository.save(statsToSave.getFirst());

        gameEventPublisher.publishAfterCommit(
                new BasketballStatsSavedEvent(stats.getGame().getId(), Instant.now(), List.of(stats.getId())));
        return stats;
    }

    @Override
    @Transactional
    public List<BasketballStats> saveStatsBulk(
            Set<BasketballStatsSaveRequest> requests,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        List<BasketballStats> statsToSave =
                super.convertSaveRequestsToEntities(requests, principal, blockedUserContext);
        List<BasketballStats> statsList = basketballStatsRepository.saveAll(statsToSave);

        List<Long> statisticIds = statsList.stream().map(BasketballStats::getId).toList();
        Long gameId = statsList.getFirst().getGame().getId();
        gameEventPublisher.publishAfterCommit(new BasketballStatsSavedEvent(gameId, Instant.now(), statisticIds));

        return statsList;
    }

    @Override
    @Transactional
    public List<BasketballStats> deleteStats(Set<Long> gameIds, Set<Long> userIds, PlaygroundPrincipal principal) {
        return super.deleteStatistics(gameIds, userIds, principal);
    }

    @Override
    protected List<BasketballStats> findAllByGameAndUserIdPairs(Set<StatisticEntityId> idsToFind) {
        Specification<BasketballStats> scoreSpecification = gameAndUserPairSpec(idsToFind);
        return basketballStatsRepository.findAll(scoreSpecification);
    }

    @Override
    protected BasketballStats createNewStatisticEntity(BasketballStatsSaveRequest req, Game game, PlaygroundUser user) {
        BasketballStats basketballStats = new BasketballStats();
        basketballStats.setUser(user);
        basketballStats.setGame(game);

        GenericShotGroup threePointers = new GenericShotGroup(
                req.getThreePointersMade().value(),
                req.getThreePointersAttempted().value());
        basketballStats.setThreePointers(threePointers);

        GenericShotGroup twoPointers = new GenericShotGroup(
                req.getTwoPointersMade().value(), req.getTwoPointersAttempted().value());
        basketballStats.setTwoPointers(twoPointers);

        GenericShotGroup freeThrows = new GenericShotGroup(
                req.getFreeThrowsMade().value(), req.getFreeThrowsAttempted().value());
        basketballStats.setFreeThrows(freeThrows);

        basketballStats.setOffensiveRebounds(req.getOffensiveRebounds().value());
        basketballStats.setDefensiveRebounds(req.getDefensiveRebounds().value());
        basketballStats.setAssists(req.getAssists().value());
        basketballStats.setSteals(req.getSteals().value());
        basketballStats.setBlocks(req.getBlocks().value());
        basketballStats.setTurnovers(req.getTurnovers().value());
        basketballStats.setPersonalFouls(req.getPersonalFouls().value());

        basketballStats.calculatePoints();
        basketballStats.calculateFieldGoals();
        basketballStats.calculateTotalRebounds();
        return basketballStats;
    }

    @Override
    protected BasketballStats updateStatisticEntity(BasketballStats entity, BasketballStatsSaveRequest req) {
        callIfNotOmitted(
                req.getTwoPointersMade(), made -> entity.getTwoPointers().setMade(made));
        callIfNotOmitted(
                req.getTwoPointersAttempted(),
                attempted -> entity.getTwoPointers().setAttempted(attempted));
        callIfNotOmitted(
                req.getThreePointersMade(), made -> entity.getThreePointers().setMade(made));
        callIfNotOmitted(
                req.getThreePointersAttempted(),
                attempted -> entity.getThreePointers().setAttempted(attempted));
        callIfNotOmitted(req.getFreeThrowsMade(), made -> entity.getFreeThrows().setMade(made));
        callIfNotOmitted(
                req.getFreeThrowsAttempted(),
                attempted -> entity.getFreeThrows().setAttempted(attempted));
        callIfNotOmitted(req.getOffensiveRebounds(), entity::setOffensiveRebounds);
        callIfNotOmitted(req.getDefensiveRebounds(), entity::setDefensiveRebounds);
        callIfNotOmitted(req.getAssists(), entity::setAssists);
        callIfNotOmitted(req.getSteals(), entity::setSteals);
        callIfNotOmitted(req.getBlocks(), entity::setBlocks);
        callIfNotOmitted(req.getTurnovers(), entity::setTurnovers);
        callIfNotOmitted(req.getPersonalFouls(), entity::setPersonalFouls);

        entity.calculatePoints();
        entity.calculateFieldGoals();
        entity.calculateTotalRebounds();
        return entity;
    }

    @Override
    protected void deleteEntities(List<Long> ids) {
        basketballStatsRepository.deleteAllByIdInBatch(ids);

        basketballStatsRepository.flush();
        entityManager.clear();
    }

    @Override
    protected JpaSpecificationExecutor<BasketballStats> getSpecificationExecutor() {
        return basketballStatsRepository;
    }
}
