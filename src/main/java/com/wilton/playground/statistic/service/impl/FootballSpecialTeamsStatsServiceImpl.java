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
import com.wilton.playground.statistic.domain.football.FootballSpecialTeamsStats;
import com.wilton.playground.statistic.repository.FootballSpecialTeamsStatsRepository;
import com.wilton.playground.statistic.service.FootballSpecialTeamsStatsService;
import com.wilton.playground.statistic.service.dto.FootballSpecialTeamsStatsSaveRequest;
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
public class FootballSpecialTeamsStatsServiceImpl
        extends AbstractStatisticService<FootballSpecialTeamsStats, FootballSpecialTeamsStatsSaveRequest>
        implements FootballSpecialTeamsStatsService {

    private static final String RESOURCE_NAME = "football-special-teams-stats";

    private final FootballSpecialTeamsStatsRepository repository;

    @PersistenceContext
    private EntityManager entityManager;

    @Autowired
    public FootballSpecialTeamsStatsServiceImpl(
            FootballSpecialTeamsStatsRepository repository,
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
                SportType.FOOTBALL,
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
                "specialTeamsStats");
        this.repository = repository;
    }

    @Override
    @Transactional(readOnly = true)
    public Window<FootballSpecialTeamsStats> getStats(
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
    public FootballSpecialTeamsStats saveStats(
            FootballSpecialTeamsStatsSaveRequest request,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        return repository.save(super.convertSaveRequestToEntity(request, principal, blockedUserContext));
    }

    @Override
    @Transactional
    public List<FootballSpecialTeamsStats> saveStatsBulk(
            Collection<FootballSpecialTeamsStatsSaveRequest> requests,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        List<FootballSpecialTeamsStats> toSave =
                super.convertSaveRequestsToEntities(requests, principal, blockedUserContext);
        return repository.saveAll(toSave);
    }

    @Override
    @Transactional
    public List<FootballSpecialTeamsStats> deleteStats(
            Set<Long> gameIds, Set<Long> userIds, PlaygroundPrincipal principal) {
        return super.deleteStatistics(gameIds, userIds, principal);
    }

    @Override
    protected List<FootballSpecialTeamsStats> findAllByGameAndUserIdPairs(Set<StatisticEntityId> idsToFind) {
        Specification<FootballSpecialTeamsStats> spec = gameAndUserPairSpec(idsToFind);
        return repository.findAll(spec);
    }

    @Override
    protected FootballSpecialTeamsStats createNewStatisticEntity(
            FootballSpecialTeamsStatsSaveRequest req, Game game, PlaygroundUser user) {
        FootballSpecialTeamsStats entity = new FootballSpecialTeamsStats();
        entity.setUser(user);
        entity.setGame(game);
        entity.setFieldGoalsMade(req.getFieldGoalsMade().value());
        entity.setFieldGoalsAttempted(req.getFieldGoalsAttempted().value());
        entity.setLongestFieldGoal(req.getLongestFieldGoal().value());
        entity.setExtraPointsMade(req.getExtraPointsMade().value());
        entity.setExtraPointsAttempted(req.getExtraPointsAttempted().value());
        entity.setPunts(req.getPunts().value());
        entity.setPuntYards(req.getPuntYards().value());
        entity.setLongestPunt(req.getLongestPunt().value());
        entity.setPuntReturns(req.getPuntReturns().value());
        entity.setPuntReturnYards(req.getPuntReturnYards().value());
        entity.setPuntReturnTouchdowns(req.getPuntReturnTouchdowns().value());
        entity.setKickReturns(req.getKickReturns().value());
        entity.setKickReturnYards(req.getKickReturnYards().value());
        entity.setKickReturnTouchdowns(req.getKickReturnTouchdowns().value());
        return entity;
    }

    @Override
    protected FootballSpecialTeamsStats updateStatisticEntity(
            FootballSpecialTeamsStats entity, FootballSpecialTeamsStatsSaveRequest req) {
        callIfNotOmitted(req.getFieldGoalsMade(), entity::setFieldGoalsMade);
        callIfNotOmitted(req.getFieldGoalsAttempted(), entity::setFieldGoalsAttempted);
        callIfNotOmitted(req.getLongestFieldGoal(), entity::setLongestFieldGoal);
        callIfNotOmitted(req.getExtraPointsMade(), entity::setExtraPointsMade);
        callIfNotOmitted(req.getExtraPointsAttempted(), entity::setExtraPointsAttempted);
        callIfNotOmitted(req.getPunts(), entity::setPunts);
        callIfNotOmitted(req.getPuntYards(), entity::setPuntYards);
        callIfNotOmitted(req.getLongestPunt(), entity::setLongestPunt);
        callIfNotOmitted(req.getPuntReturns(), entity::setPuntReturns);
        callIfNotOmitted(req.getPuntReturnYards(), entity::setPuntReturnYards);
        callIfNotOmitted(req.getPuntReturnTouchdowns(), entity::setPuntReturnTouchdowns);
        callIfNotOmitted(req.getKickReturns(), entity::setKickReturns);
        callIfNotOmitted(req.getKickReturnYards(), entity::setKickReturnYards);
        callIfNotOmitted(req.getKickReturnTouchdowns(), entity::setKickReturnTouchdowns);
        return entity;
    }

    @Override
    protected void deleteEntities(List<Long> ids) {
        repository.deleteAllByIdInBatch(ids);
        repository.flush();
        entityManager.clear();
    }

    @Override
    protected JpaSpecificationExecutor<FootballSpecialTeamsStats> getSpecificationExecutor() {
        return repository;
    }
}
