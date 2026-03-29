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
import com.wilton.playground.statistic.domain.baseball.BaseballFieldingStats;
import com.wilton.playground.statistic.repository.BaseballFieldingStatsRepository;
import com.wilton.playground.statistic.service.BaseballFieldingStatsService;
import com.wilton.playground.statistic.service.dto.BaseballFieldingStatsSaveRequest;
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
public class BaseballFieldingStatsServiceImpl
        extends AbstractStatisticService<BaseballFieldingStats, BaseballFieldingStatsSaveRequest>
        implements BaseballFieldingStatsService {

    private static final String RESOURCE_NAME = "baseball-fielding-stats";

    private final BaseballFieldingStatsRepository repository;

    @PersistenceContext
    private EntityManager entityManager;

    @Autowired
    public BaseballFieldingStatsServiceImpl(
            BaseballFieldingStatsRepository repository,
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
    public Window<BaseballFieldingStats> getStats(
            Set<Long> gameIds,
            Set<Long> playerIds,
            Scrollable scrollable,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        return super.getStatistics(gameIds, playerIds, scrollable, principal, blockedUserContext);
    }

    @Override
    @Transactional
    public BaseballFieldingStats saveStats(
            BaseballFieldingStatsSaveRequest request,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        List<BaseballFieldingStats> toSave =
                super.convertSaveRequestsToEntities(Set.of(request), principal, blockedUserContext);
        return repository.save(toSave.getFirst());
    }

    @Override
    @Transactional
    public List<BaseballFieldingStats> saveStatsBulk(
            Set<BaseballFieldingStatsSaveRequest> requests,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        List<BaseballFieldingStats> toSave =
                super.convertSaveRequestsToEntities(requests, principal, blockedUserContext);
        return repository.saveAll(toSave);
    }

    @Override
    @Transactional
    public List<BaseballFieldingStats> deleteStats(
            Set<Long> gameIds, Set<Long> playerIds, PlaygroundPrincipal principal) {
        return super.deleteStatistics(gameIds, playerIds, principal);
    }

    @Override
    protected List<BaseballFieldingStats> findAllByGameAndPlayerIdPairs(Set<StatisticEntityId> idsToFind) {
        Specification<BaseballFieldingStats> spec = gameAndPlayerPairSpec(idsToFind);
        return repository.findAll(spec);
    }

    @Override
    protected BaseballFieldingStats createNewStatisticEntity(
            BaseballFieldingStatsSaveRequest req, Game game, Player player) {
        BaseballFieldingStats entity = new BaseballFieldingStats();
        entity.setPlayer(player);
        entity.setGame(game);
        entity.setPutouts(req.getPutouts().value());
        entity.setAssists(req.getAssists().value());
        entity.setErrors(req.getErrors().value());
        entity.calculateFieldingPercentage();
        return entity;
    }

    @Override
    protected BaseballFieldingStats updateStatisticEntity(
            BaseballFieldingStats entity, BaseballFieldingStatsSaveRequest req) {
        callIfNotOmitted(req.getPutouts(), entity::setPutouts);
        callIfNotOmitted(req.getAssists(), entity::setAssists);
        callIfNotOmitted(req.getErrors(), entity::setErrors);
        entity.calculateFieldingPercentage();
        return entity;
    }

    @Override
    protected void deleteEntities(List<Long> ids) {
        repository.deleteAllByIdInBatch(ids);
        repository.flush();
        entityManager.clear();
    }

    @Override
    protected JpaSpecificationExecutor<BaseballFieldingStats> getSpecificationExecutor() {
        return repository;
    }

    @Override
    protected Window<BaseballFieldingStats> fetchFromDb(Set<Long> gameIds, Set<Long> playerIds, Scrollable scrollable) {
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
