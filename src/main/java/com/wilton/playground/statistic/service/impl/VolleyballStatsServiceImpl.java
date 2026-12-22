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
import com.wilton.playground.statistic.domain.volleyball.VolleyballStats;
import com.wilton.playground.statistic.repository.VolleyballStatsRepository;
import com.wilton.playground.statistic.service.VolleyballStatsService;
import com.wilton.playground.statistic.service.dto.StatisticEntityId;
import com.wilton.playground.statistic.service.dto.VolleyballStatsSaveRequest;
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
public class VolleyballStatsServiceImpl extends AbstractStatisticService<VolleyballStats, VolleyballStatsSaveRequest>
        implements VolleyballStatsService {
    private static final String VOLLEYBALL_STATS_RESOURCE_NAME = "volleyball-stats";

    private final VolleyballStatsRepository volleyballStatsRepository;

    @PersistenceContext
    private EntityManager entityManager;

    @Autowired
    public VolleyballStatsServiceImpl(
            VolleyballStatsRepository volleyballStatsRepository,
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
                VOLLEYBALL_STATS_RESOURCE_NAME,
                SportType.VOLLEYBALL,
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
        this.volleyballStatsRepository = volleyballStatsRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public Window<VolleyballStats> getStats(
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
    public VolleyballStats saveStats(
            VolleyballStatsSaveRequest request, PlaygroundPrincipal principal, BlockedUserContext blockedUserContext) {
        return volleyballStatsRepository.save(super.convertSaveRequestToEntity(request, principal, blockedUserContext));
    }

    @Override
    @Transactional
    public List<VolleyballStats> saveStatsBulk(
            Collection<VolleyballStatsSaveRequest> requests,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        List<VolleyballStats> toSave = super.convertSaveRequestsToEntities(requests, principal, blockedUserContext);
        return volleyballStatsRepository.saveAll(toSave);
    }

    @Override
    @Transactional
    public List<VolleyballStats> deleteStats(Set<Long> gameIds, Set<Long> userIds, PlaygroundPrincipal principal) {
        return super.deleteStatistics(gameIds, userIds, principal);
    }

    @Override
    protected List<VolleyballStats> findAllByGameAndUserIdPairs(Set<StatisticEntityId> idsToFind) {
        Specification<VolleyballStats> spec = gameAndUserPairSpec(idsToFind);
        return volleyballStatsRepository.findAll(spec);
    }

    @Override
    protected VolleyballStats createNewStatisticEntity(VolleyballStatsSaveRequest req, Game game, PlaygroundUser user) {
        VolleyballStats stats = new VolleyballStats();
        stats.setUser(user);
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
        return stats;
    }

    @Override
    protected VolleyballStats updateStatisticEntity(VolleyballStats entity, VolleyballStatsSaveRequest req) {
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
        return entity;
    }

    @Override
    protected void deleteEntities(List<Long> ids) {
        volleyballStatsRepository.deleteAllByIdInBatch(ids);
        volleyballStatsRepository.flush();
        entityManager.clear();
    }

    @Override
    protected JpaSpecificationExecutor<VolleyballStats> getSpecificationExecutor() {
        return volleyballStatsRepository;
    }
}
