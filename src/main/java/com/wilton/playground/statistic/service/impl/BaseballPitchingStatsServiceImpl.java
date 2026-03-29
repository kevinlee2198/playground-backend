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
import com.wilton.playground.statistic.domain.baseball.BaseballPitchingStats;
import com.wilton.playground.statistic.repository.BaseballPitchingStatsRepository;
import com.wilton.playground.statistic.service.BaseballPitchingStatsService;
import com.wilton.playground.statistic.service.dto.BaseballPitchingStatsSaveRequest;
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
public class BaseballPitchingStatsServiceImpl
        extends AbstractStatisticService<BaseballPitchingStats, BaseballPitchingStatsSaveRequest>
        implements BaseballPitchingStatsService {

    private static final String RESOURCE_NAME = "baseball-pitching-stats";

    private final BaseballPitchingStatsRepository repository;

    @PersistenceContext
    private EntityManager entityManager;

    @Autowired
    public BaseballPitchingStatsServiceImpl(
            BaseballPitchingStatsRepository repository,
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
    public Window<BaseballPitchingStats> getStats(
            Set<Long> gameIds,
            Set<Long> playerIds,
            Scrollable scrollable,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        return super.getStatistics(gameIds, playerIds, scrollable, principal, blockedUserContext);
    }

    @Override
    @Transactional
    public BaseballPitchingStats saveStats(
            BaseballPitchingStatsSaveRequest request,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        List<BaseballPitchingStats> toSave =
                super.convertSaveRequestsToEntities(Set.of(request), principal, blockedUserContext);
        return repository.save(toSave.getFirst());
    }

    @Override
    @Transactional
    public List<BaseballPitchingStats> saveStatsBulk(
            Set<BaseballPitchingStatsSaveRequest> requests,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        List<BaseballPitchingStats> toSave =
                super.convertSaveRequestsToEntities(requests, principal, blockedUserContext);
        return repository.saveAll(toSave);
    }

    @Override
    @Transactional
    public List<BaseballPitchingStats> deleteStats(
            Set<Long> gameIds, Set<Long> playerIds, PlaygroundPrincipal principal) {
        return super.deleteStatistics(gameIds, playerIds, principal);
    }

    @Override
    protected List<BaseballPitchingStats> findAllByGameAndPlayerIdPairs(Set<StatisticEntityId> idsToFind) {
        Specification<BaseballPitchingStats> spec = gameAndPlayerPairSpec(idsToFind);
        return repository.findAll(spec);
    }

    @Override
    protected BaseballPitchingStats createNewStatisticEntity(
            BaseballPitchingStatsSaveRequest req, Game game, Player player) {
        BaseballPitchingStats entity = new BaseballPitchingStats();
        entity.setPlayer(player);
        entity.setGame(game);
        entity.setInningsPitchedThirds(req.getInningsPitchedThirds().value());
        entity.setHitsAllowed(req.getHitsAllowed().value());
        entity.setRunsAllowed(req.getRunsAllowed().value());
        entity.setEarnedRuns(req.getEarnedRuns().value());
        entity.setWalks(req.getWalks().value());
        entity.setStrikeouts(req.getStrikeouts().value());
        entity.setHomeRunsAllowed(req.getHomeRunsAllowed().value());
        entity.setHitBatsmen(req.getHitBatsmen().value());
        entity.setWildPitches(req.getWildPitches().value());
        entity.setPitchCount(req.getPitchCount().value());
        entity.setWin(req.getWin().value());
        entity.setLoss(req.getLoss().value());
        entity.setCreditedSave(req.getCreditedSave().value());
        entity.calculateEra();
        return entity;
    }

    @Override
    protected BaseballPitchingStats updateStatisticEntity(
            BaseballPitchingStats entity, BaseballPitchingStatsSaveRequest req) {
        callIfNotOmitted(req.getInningsPitchedThirds(), entity::setInningsPitchedThirds);
        callIfNotOmitted(req.getHitsAllowed(), entity::setHitsAllowed);
        callIfNotOmitted(req.getRunsAllowed(), entity::setRunsAllowed);
        callIfNotOmitted(req.getEarnedRuns(), entity::setEarnedRuns);
        callIfNotOmitted(req.getWalks(), entity::setWalks);
        callIfNotOmitted(req.getStrikeouts(), entity::setStrikeouts);
        callIfNotOmitted(req.getHomeRunsAllowed(), entity::setHomeRunsAllowed);
        callIfNotOmitted(req.getHitBatsmen(), entity::setHitBatsmen);
        callIfNotOmitted(req.getWildPitches(), entity::setWildPitches);
        callIfNotOmitted(req.getPitchCount(), entity::setPitchCount);
        callIfNotOmitted(req.getWin(), entity::setWin);
        callIfNotOmitted(req.getLoss(), entity::setLoss);
        callIfNotOmitted(req.getCreditedSave(), entity::setCreditedSave);
        entity.calculateEra();
        return entity;
    }

    @Override
    protected void deleteEntities(List<Long> ids) {
        repository.deleteAllByIdInBatch(ids);
        repository.flush();
        entityManager.clear();
    }

    @Override
    protected JpaSpecificationExecutor<BaseballPitchingStats> getSpecificationExecutor() {
        return repository;
    }

    @Override
    protected Window<BaseballPitchingStats> fetchFromDb(Set<Long> gameIds, Set<Long> playerIds, Scrollable scrollable) {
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
