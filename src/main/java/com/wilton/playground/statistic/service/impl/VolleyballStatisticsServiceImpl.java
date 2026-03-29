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
import com.wilton.playground.statistic.domain.volleyball.VolleyballStatistics;
import com.wilton.playground.statistic.repository.VolleyballStatisticsRepository;
import com.wilton.playground.statistic.service.VolleyballStatisticsService;
import com.wilton.playground.statistic.service.dto.StatisticEntityId;
import com.wilton.playground.statistic.service.dto.VolleyballStatisticsSaveRequest;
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
public class VolleyballStatisticsServiceImpl
        extends AbstractStatisticService<VolleyballStatistics, VolleyballStatisticsSaveRequest>
        implements VolleyballStatisticsService {
    private static final String VOLLEYBALL_STATISTICS_RESOURCE_NAME = "volleyball-statistics";

    private final VolleyballStatisticsRepository volleyballStatisticsRepository;

    @PersistenceContext
    private EntityManager entityManager;

    @Autowired
    public VolleyballStatisticsServiceImpl(
            VolleyballStatisticsRepository volleyballStatisticsRepository,
            GameService gameService,
            GameParticipantService gameParticipantService,
            PlayerRepository playerRepository,
            PermissionService permissionService,
            GameParticipantUserIdResolver gameParticipantUserIdResolver,
            GameOwnershipResolver gameOwnershipResolver) {
        super(
                VOLLEYBALL_STATISTICS_RESOURCE_NAME,
                SportType.VOLLEYBALL,
                gameService,
                gameParticipantService,
                playerRepository,
                permissionService,
                gameParticipantUserIdResolver,
                gameOwnershipResolver);
        this.volleyballStatisticsRepository = volleyballStatisticsRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public Window<VolleyballStatistics> getStatistics(
            Set<Long> gameIds,
            Set<Long> playerIds,
            Scrollable scrollable,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        return super.getStatistics(gameIds, playerIds, scrollable, principal, blockedUserContext);
    }

    @Override
    @Transactional
    public VolleyballStatistics saveStatistics(
            VolleyballStatisticsSaveRequest request,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        List<VolleyballStatistics> toSave =
                super.convertSaveRequestsToEntities(Set.of(request), principal, blockedUserContext);
        return volleyballStatisticsRepository.save(toSave.getFirst());
    }

    @Override
    @Transactional
    public List<VolleyballStatistics> saveStatisticsBulk(
            Set<VolleyballStatisticsSaveRequest> requests,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        List<VolleyballStatistics> toSave =
                super.convertSaveRequestsToEntities(requests, principal, blockedUserContext);
        return volleyballStatisticsRepository.saveAll(toSave);
    }

    @Override
    @Transactional
    public List<VolleyballStatistics> deleteStatistics(
            Set<Long> gameIds, Set<Long> playerIds, PlaygroundPrincipal principal) {
        return super.deleteStatistics(gameIds, playerIds, principal);
    }

    @Override
    protected List<VolleyballStatistics> findAllByGameAndPlayerIdPairs(Set<StatisticEntityId> idsToFind) {
        Specification<VolleyballStatistics> spec = gameAndPlayerPairSpec(idsToFind);
        return volleyballStatisticsRepository.findAll(spec);
    }

    @Override
    protected VolleyballStatistics createNewStatisticEntity(
            VolleyballStatisticsSaveRequest req, Game game, Player player) {
        VolleyballStatistics stats = new VolleyballStatistics();
        stats.setPlayer(player);
        stats.setGame(game);
        stats.setKills(req.getKills().value());
        stats.setAttackErrors(req.getAttackErrors().value());
        stats.setAttackAttempts(req.getAttackAttempts().value());
        stats.setAces(req.getAces().value());
        stats.setServiceErrors(req.getServiceErrors().value());
        stats.setBlocks(req.getBlocks().value());
        stats.setBlockErrors(req.getBlockErrors().value());
        stats.setDigs(req.getDigs().value());
        stats.setReceptionErrors(req.getReceptionErrors().value());
        stats.setAssists(req.getAssists().value());
        stats.calculatePoints();
        return stats;
    }

    @Override
    protected VolleyballStatistics updateStatisticEntity(
            VolleyballStatistics entity, VolleyballStatisticsSaveRequest req) {
        callIfNotOmitted(req.getKills(), entity::setKills);
        callIfNotOmitted(req.getAttackErrors(), entity::setAttackErrors);
        callIfNotOmitted(req.getAttackAttempts(), entity::setAttackAttempts);
        callIfNotOmitted(req.getAces(), entity::setAces);
        callIfNotOmitted(req.getServiceErrors(), entity::setServiceErrors);
        callIfNotOmitted(req.getBlocks(), entity::setBlocks);
        callIfNotOmitted(req.getBlockErrors(), entity::setBlockErrors);
        callIfNotOmitted(req.getDigs(), entity::setDigs);
        callIfNotOmitted(req.getReceptionErrors(), entity::setReceptionErrors);
        callIfNotOmitted(req.getAssists(), entity::setAssists);
        entity.calculatePoints();
        return entity;
    }

    @Override
    protected void deleteEntities(List<Long> ids) {
        volleyballStatisticsRepository.deleteAllByIdInBatch(ids);
        volleyballStatisticsRepository.flush();
        entityManager.clear();
    }

    @Override
    protected JpaSpecificationExecutor<VolleyballStatistics> getSpecificationExecutor() {
        return volleyballStatisticsRepository;
    }

    @Override
    protected Window<VolleyballStatistics> fetchFromDb(Set<Long> gameIds, Set<Long> playerIds, Scrollable scrollable) {
        if (!CollectionUtils.isEmpty(gameIds) && !CollectionUtils.isEmpty(playerIds)) {
            return volleyballStatisticsRepository.findAllByGame_IdInAndPlayer_IdIn(
                    gameIds, playerIds, scrollable.position(), scrollable.limit(), scrollable.sort());
        } else if (CollectionUtils.isEmpty(gameIds)) {
            return volleyballStatisticsRepository.findAllByPlayer_IdIn(
                    playerIds, scrollable.position(), scrollable.limit(), scrollable.sort());
        } else {
            return volleyballStatisticsRepository.findAllByGame_IdIn(
                    gameIds, scrollable.position(), scrollable.limit(), scrollable.sort());
        }
    }
}
