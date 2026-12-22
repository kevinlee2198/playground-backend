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
import com.wilton.playground.statistic.domain.baseball.BaseballPitchingStats;
import com.wilton.playground.statistic.repository.BaseballPitchingStatsRepository;
import com.wilton.playground.statistic.service.BaseballPitchingStatsService;
import com.wilton.playground.statistic.service.dto.BaseballPitchingStatsSaveRequest;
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
            PlaygroundUserRepository playgroundUserRepository,
            PermissionService permissionService,
            GameParticipantUserIdResolver gameParticipantUserIdResolver,
            GameOwnershipResolver gameOwnershipResolver,
            GamePermissionPrincipals gamePermissionPrincipals,
            GameWriteGate gameWriteGate,
            GameResultPresence gameResultPresence,
            AdvisoryLock advisoryLock) {
        super(
                RESOURCE_NAME,
                SportType.BASEBALL,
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
                "pitchingStats");
        this.repository = repository;
    }

    @Override
    @Transactional(readOnly = true)
    public Window<BaseballPitchingStats> getStats(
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
    public BaseballPitchingStats saveStats(
            BaseballPitchingStatsSaveRequest request,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        return repository.save(super.convertSaveRequestToEntity(request, principal, blockedUserContext));
    }

    @Override
    @Transactional
    public List<BaseballPitchingStats> saveStatsBulk(
            Collection<BaseballPitchingStatsSaveRequest> requests,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        List<BaseballPitchingStats> toSave =
                super.convertSaveRequestsToEntities(requests, principal, blockedUserContext);
        return repository.saveAll(toSave);
    }

    @Override
    @Transactional
    public List<BaseballPitchingStats> deleteStats(
            Set<Long> gameIds, Set<Long> userIds, PlaygroundPrincipal principal) {
        return super.deleteStatistics(gameIds, userIds, principal);
    }

    @Override
    protected List<BaseballPitchingStats> findAllByGameAndUserIdPairs(Set<StatisticEntityId> idsToFind) {
        Specification<BaseballPitchingStats> spec = gameAndUserPairSpec(idsToFind);
        return repository.findAll(spec);
    }

    @Override
    protected BaseballPitchingStats createNewStatisticEntity(
            BaseballPitchingStatsSaveRequest req, Game game, PlaygroundUser user) {
        BaseballPitchingStats entity = new BaseballPitchingStats();
        entity.setUser(user);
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
}
