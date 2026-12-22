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
import com.wilton.playground.statistic.domain.pickleball.PickleballStats;
import com.wilton.playground.statistic.repository.PickleballStatsRepository;
import com.wilton.playground.statistic.service.PickleballStatsService;
import com.wilton.playground.statistic.service.dto.PickleballStatsSaveRequest;
import com.wilton.playground.statistic.service.dto.StatisticEntityId;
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
public class PickleballStatsServiceImpl extends AbstractStatisticService<PickleballStats, PickleballStatsSaveRequest>
        implements PickleballStatsService {
    private static final String PICKLEBALL_STATS_RESOURCE_NAME = "pickleball-stats";

    private final PickleballStatsRepository pickleballStatsRepository;

    @PersistenceContext
    private EntityManager entityManager;

    @Autowired
    public PickleballStatsServiceImpl(
            PickleballStatsRepository pickleballStatsRepository,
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
                PICKLEBALL_STATS_RESOURCE_NAME,
                SportType.PICKLEBALL,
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
        this.pickleballStatsRepository = pickleballStatsRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public Window<PickleballStats> getStats(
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
    public PickleballStats saveStats(
            PickleballStatsSaveRequest request, PlaygroundPrincipal principal, BlockedUserContext blockedUserContext) {
        return pickleballStatsRepository.save(super.convertSaveRequestToEntity(request, principal, blockedUserContext));
    }

    @Override
    @Transactional
    public List<PickleballStats> saveStatsBulk(
            Collection<PickleballStatsSaveRequest> requests,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        List<PickleballStats> toSave = super.convertSaveRequestsToEntities(requests, principal, blockedUserContext);
        return pickleballStatsRepository.saveAll(toSave);
    }

    @Override
    @Transactional
    public List<PickleballStats> deleteStats(Set<Long> gameIds, Set<Long> userIds, PlaygroundPrincipal principal) {
        return super.deleteStatistics(gameIds, userIds, principal);
    }

    @Override
    protected List<PickleballStats> findAllByGameAndUserIdPairs(Set<StatisticEntityId> idsToFind) {
        Specification<PickleballStats> spec = gameAndUserPairSpec(idsToFind);
        return pickleballStatsRepository.findAll(spec);
    }

    @Override
    protected PickleballStats createNewStatisticEntity(PickleballStatsSaveRequest req, Game game, PlaygroundUser user) {
        PickleballStats stats = new PickleballStats();
        stats.setUser(user);
        stats.setGame(game);
        stats.setAces(req.getAces().value());
        stats.setFaults(req.getFaults().value());
        stats.setDoubleFaults(req.getDoubleFaults().value());
        stats.setPointsWon(req.getPointsWon().value());
        stats.setWinners(req.getWinners().value());
        stats.setUnforcedErrors(req.getUnforcedErrors().value());
        stats.setForcedErrors(req.getForcedErrors().value());
        stats.setDinks(req.getDinks().value());
        stats.setDrives(req.getDrives().value());
        stats.setDrops(req.getDrops().value());
        stats.setLobs(req.getLobs().value());
        stats.setVolleys(req.getVolleys().value());
        stats.setOverheads(req.getOverheads().value());
        return stats;
    }

    @Override
    protected PickleballStats updateStatisticEntity(PickleballStats entity, PickleballStatsSaveRequest req) {
        callIfNotOmitted(req.getAces(), entity::setAces);
        callIfNotOmitted(req.getFaults(), entity::setFaults);
        callIfNotOmitted(req.getDoubleFaults(), entity::setDoubleFaults);
        callIfNotOmitted(req.getPointsWon(), entity::setPointsWon);
        callIfNotOmitted(req.getWinners(), entity::setWinners);
        callIfNotOmitted(req.getUnforcedErrors(), entity::setUnforcedErrors);
        callIfNotOmitted(req.getForcedErrors(), entity::setForcedErrors);
        callIfNotOmitted(req.getDinks(), entity::setDinks);
        callIfNotOmitted(req.getDrives(), entity::setDrives);
        callIfNotOmitted(req.getDrops(), entity::setDrops);
        callIfNotOmitted(req.getLobs(), entity::setLobs);
        callIfNotOmitted(req.getVolleys(), entity::setVolleys);
        callIfNotOmitted(req.getOverheads(), entity::setOverheads);
        return entity;
    }

    @Override
    protected void deleteEntities(List<Long> ids) {
        pickleballStatsRepository.deleteAllByIdInBatch(ids);
        pickleballStatsRepository.flush();
        entityManager.clear();
    }

    @Override
    protected JpaSpecificationExecutor<PickleballStats> getSpecificationExecutor() {
        return pickleballStatsRepository;
    }
}
