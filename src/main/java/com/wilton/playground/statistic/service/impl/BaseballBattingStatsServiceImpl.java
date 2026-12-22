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
import com.wilton.playground.statistic.domain.baseball.BaseballBattingStats;
import com.wilton.playground.statistic.repository.BaseballBattingStatsRepository;
import com.wilton.playground.statistic.service.BaseballBattingStatsService;
import com.wilton.playground.statistic.service.dto.BaseballBattingStatsSaveRequest;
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
                "battingStats");
        this.repository = repository;
    }

    @Override
    @Transactional(readOnly = true)
    public Window<BaseballBattingStats> getStats(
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
    public BaseballBattingStats saveStats(
            BaseballBattingStatsSaveRequest request,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        return repository.save(super.convertSaveRequestToEntity(request, principal, blockedUserContext));
    }

    @Override
    @Transactional
    public List<BaseballBattingStats> saveStatsBulk(
            Collection<BaseballBattingStatsSaveRequest> requests,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        List<BaseballBattingStats> toSave =
                super.convertSaveRequestsToEntities(requests, principal, blockedUserContext);
        return repository.saveAll(toSave);
    }

    @Override
    @Transactional
    public List<BaseballBattingStats> deleteStats(Set<Long> gameIds, Set<Long> userIds, PlaygroundPrincipal principal) {
        return super.deleteStatistics(gameIds, userIds, principal);
    }

    @Override
    protected List<BaseballBattingStats> findAllByGameAndUserIdPairs(Set<StatisticEntityId> idsToFind) {
        Specification<BaseballBattingStats> spec = gameAndUserPairSpec(idsToFind);
        return repository.findAll(spec);
    }

    @Override
    protected BaseballBattingStats createNewStatisticEntity(
            BaseballBattingStatsSaveRequest req, Game game, PlaygroundUser user) {
        BaseballBattingStats entity = new BaseballBattingStats();
        entity.setUser(user);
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
}
