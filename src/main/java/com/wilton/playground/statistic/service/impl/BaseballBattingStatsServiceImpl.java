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
import com.wilton.playground.statistic.domain.baseball.BaseballBattingStats;
import com.wilton.playground.statistic.repository.BaseballBattingStatsRepository;
import com.wilton.playground.statistic.service.BaseballBattingStatsService;
import com.wilton.playground.statistic.service.dto.BaseballBattingStatsSaveRequest;
import com.wilton.playground.statistic.service.dto.StatisticEntityId;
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
public class BaseballBattingStatsServiceImpl
        extends AbstractStatisticService<BaseballBattingStats, BaseballBattingStatsSaveRequest>
        implements BaseballBattingStatsService {

    private static final String RESOURCE_NAME = "baseball-batting-stats";

    private final BaseballBattingStatsRepository repository;

    @PersistenceContext
    private EntityManager entityManager;

    @Autowired
    public BaseballBattingStatsServiceImpl(
            BaseballBattingStatsRepository repository,
            GameService gameService,
            GameParticipantService gameParticipantService,
            PlayerRepository playerRepository,
            PermissionService permissionService,
            GameParticipantUserIdResolver gameParticipantUserIdResolver,
            GameOwnershipResolver gameOwnershipResolver) {
        super(
                RESOURCE_NAME,
                SportType.BASEBALL,
                gameService,
                gameParticipantService,
                playerRepository,
                permissionService,
                gameParticipantUserIdResolver,
                gameOwnershipResolver);
        this.repository = repository;
    }

    @Override
    @Transactional(readOnly = true)
    public Window<BaseballBattingStats> getStats(
            Set<Long> gameIds,
            Set<Long> playerIds,
            Scrollable scrollable,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        return super.getStatistics(gameIds, playerIds, scrollable, principal, blockedUserContext);
    }

    @Override
    @Transactional
    public BaseballBattingStats saveStats(
            BaseballBattingStatsSaveRequest request,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        List<BaseballBattingStats> toSave =
                super.convertSaveRequestsToEntities(Set.of(request), principal, blockedUserContext);
        return repository.save(toSave.getFirst());
    }

    @Override
    @Transactional
    public List<BaseballBattingStats> saveStatsBulk(
            Set<BaseballBattingStatsSaveRequest> requests,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        List<BaseballBattingStats> toSave =
                super.convertSaveRequestsToEntities(requests, principal, blockedUserContext);
        return repository.saveAll(toSave);
    }

    @Override
    @Transactional
    public List<BaseballBattingStats> deleteStats(
            Set<Long> gameIds, Set<Long> playerIds, PlaygroundPrincipal principal) {
        return super.deleteStatistics(gameIds, playerIds, principal);
    }

    @Override
    protected List<BaseballBattingStats> findAllByGameAndPlayerIdPairs(Set<StatisticEntityId> idsToFind) {
        Specification<BaseballBattingStats> spec = gameAndPlayerPairSpec(idsToFind);
        return repository.findAll(spec);
    }

    @Override
    protected BaseballBattingStats createNewStatisticEntity(
            BaseballBattingStatsSaveRequest req, Game game, Player player) {
        BaseballBattingStats entity = new BaseballBattingStats();
        entity.setPlayer(player);
        entity.setGame(game);
        entity.setAtBats(req.getAtBats().value());
        entity.setRuns(req.getRuns().value());
        entity.setHits(req.getHits().value());
        entity.setDoubles(req.getDoubles().value());
        entity.setTriples(req.getTriples().value());
        entity.setHomeRuns(req.getHomeRuns().value());
        entity.setRbi(req.getRbi().value());
        entity.setWalks(req.getWalks().value());
        entity.setStrikeouts(req.getStrikeouts().value());
        entity.setStolenBases(req.getStolenBases().value());
        entity.setCaughtStealing(req.getCaughtStealing().value());
        entity.setHitByPitch(req.getHitByPitch().value());
        entity.setSacrifices(req.getSacrifices().value());
        entity.calculateBattingAverage();
        return entity;
    }

    @Override
    protected BaseballBattingStats updateStatisticEntity(
            BaseballBattingStats entity, BaseballBattingStatsSaveRequest req) {
        callIfNotOmitted(req.getAtBats(), entity::setAtBats);
        callIfNotOmitted(req.getRuns(), entity::setRuns);
        callIfNotOmitted(req.getHits(), entity::setHits);
        callIfNotOmitted(req.getDoubles(), entity::setDoubles);
        callIfNotOmitted(req.getTriples(), entity::setTriples);
        callIfNotOmitted(req.getHomeRuns(), entity::setHomeRuns);
        callIfNotOmitted(req.getRbi(), entity::setRbi);
        callIfNotOmitted(req.getWalks(), entity::setWalks);
        callIfNotOmitted(req.getStrikeouts(), entity::setStrikeouts);
        callIfNotOmitted(req.getStolenBases(), entity::setStolenBases);
        callIfNotOmitted(req.getCaughtStealing(), entity::setCaughtStealing);
        callIfNotOmitted(req.getHitByPitch(), entity::setHitByPitch);
        callIfNotOmitted(req.getSacrifices(), entity::setSacrifices);
        entity.calculateBattingAverage();
        return entity;
    }

    @Override
    protected void deleteEntities(List<Long> ids) {
        repository.deleteAllByIdInBatch(ids);
        repository.flush();
        entityManager.clear();
    }

    @Override
    protected JpaSpecificationExecutor<BaseballBattingStats> getSpecificationExecutor() {
        return repository;
    }

    @Override
    protected Window<BaseballBattingStats> fetchFromDb(Set<Long> gameIds, Set<Long> playerIds, Scrollable scrollable) {
        if (!CollectionUtils.isEmpty(gameIds) && !CollectionUtils.isEmpty(playerIds)) {
            return repository.findAllByGame_IdInAndPlayer_IdIn(
                    gameIds, playerIds, scrollable.position(), scrollable.limit(), scrollable.sort());
        } else if (CollectionUtils.isEmpty(gameIds)) {
            return repository.findAllByPlayer_IdIn(
                    playerIds, scrollable.position(), scrollable.limit(), scrollable.sort());
        } else {
            return repository.findAllByGame_IdIn(gameIds, scrollable.position(), scrollable.limit(), scrollable.sort());
        }
    }
}
