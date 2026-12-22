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
import com.wilton.playground.statistic.domain.football.FootballDefensiveStats;
import com.wilton.playground.statistic.repository.FootballDefensiveStatsRepository;
import com.wilton.playground.statistic.service.FootballDefensiveStatsService;
import com.wilton.playground.statistic.service.dto.FootballDefensiveStatsSaveRequest;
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
public class FootballDefensiveStatsServiceImpl
        extends AbstractStatisticService<FootballDefensiveStats, FootballDefensiveStatsSaveRequest>
        implements FootballDefensiveStatsService {

    private static final String RESOURCE_NAME = "football-defensive-stats";

    private final FootballDefensiveStatsRepository repository;

    @PersistenceContext
    private EntityManager entityManager;

    @Autowired
    public FootballDefensiveStatsServiceImpl(
            FootballDefensiveStatsRepository repository,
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
                "defensiveStats");
        this.repository = repository;
    }

    @Override
    @Transactional(readOnly = true)
    public Window<FootballDefensiveStats> getStats(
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
    public FootballDefensiveStats saveStats(
            FootballDefensiveStatsSaveRequest request,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        return repository.save(super.convertSaveRequestToEntity(request, principal, blockedUserContext));
    }

    @Override
    @Transactional
    public List<FootballDefensiveStats> saveStatsBulk(
            Collection<FootballDefensiveStatsSaveRequest> requests,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        List<FootballDefensiveStats> toSave =
                super.convertSaveRequestsToEntities(requests, principal, blockedUserContext);
        return repository.saveAll(toSave);
    }

    @Override
    @Transactional
    public List<FootballDefensiveStats> deleteStats(
            Set<Long> gameIds, Set<Long> userIds, PlaygroundPrincipal principal) {
        return super.deleteStatistics(gameIds, userIds, principal);
    }

    @Override
    protected List<FootballDefensiveStats> findAllByGameAndUserIdPairs(Set<StatisticEntityId> idsToFind) {
        Specification<FootballDefensiveStats> spec = gameAndUserPairSpec(idsToFind);
        return repository.findAll(spec);
    }

    @Override
    protected FootballDefensiveStats createNewStatisticEntity(
            FootballDefensiveStatsSaveRequest req, Game game, PlaygroundUser user) {
        FootballDefensiveStats entity = new FootballDefensiveStats();
        entity.setUser(user);
        entity.setGame(game);
        entity.setSoloTackles(req.getSoloTackles().value());
        entity.setAssistedTackles(req.getAssistedTackles().value());
        entity.setSacks(req.getSacks().value());
        entity.setTacklesForLoss(req.getTacklesForLoss().value());
        entity.setPassesDefended(req.getPassesDefended().value());
        entity.setInterceptions(req.getInterceptions().value());
        entity.setInterceptionReturnYards(req.getInterceptionReturnYards().value());
        entity.setInterceptionReturnTouchdowns(
                req.getInterceptionReturnTouchdowns().value());
        entity.setForcedFumbles(req.getForcedFumbles().value());
        entity.setFumbleRecoveries(req.getFumbleRecoveries().value());
        entity.setFumbleReturnYards(req.getFumbleReturnYards().value());
        entity.setFumbleReturnTouchdowns(req.getFumbleReturnTouchdowns().value());
        entity.setSafeties(req.getSafeties().value());
        return entity;
    }

    @Override
    protected FootballDefensiveStats updateStatisticEntity(
            FootballDefensiveStats entity, FootballDefensiveStatsSaveRequest req) {
        callIfNotOmitted(req.getSoloTackles(), entity::setSoloTackles);
        callIfNotOmitted(req.getAssistedTackles(), entity::setAssistedTackles);
        callIfNotOmitted(req.getSacks(), entity::setSacks);
        callIfNotOmitted(req.getTacklesForLoss(), entity::setTacklesForLoss);
        callIfNotOmitted(req.getPassesDefended(), entity::setPassesDefended);
        callIfNotOmitted(req.getInterceptions(), entity::setInterceptions);
        callIfNotOmitted(req.getInterceptionReturnYards(), entity::setInterceptionReturnYards);
        callIfNotOmitted(req.getInterceptionReturnTouchdowns(), entity::setInterceptionReturnTouchdowns);
        callIfNotOmitted(req.getForcedFumbles(), entity::setForcedFumbles);
        callIfNotOmitted(req.getFumbleRecoveries(), entity::setFumbleRecoveries);
        callIfNotOmitted(req.getFumbleReturnYards(), entity::setFumbleReturnYards);
        callIfNotOmitted(req.getFumbleReturnTouchdowns(), entity::setFumbleReturnTouchdowns);
        callIfNotOmitted(req.getSafeties(), entity::setSafeties);
        return entity;
    }

    @Override
    protected void deleteEntities(List<Long> ids) {
        repository.deleteAllByIdInBatch(ids);
        repository.flush();
        entityManager.clear();
    }

    @Override
    protected JpaSpecificationExecutor<FootballDefensiveStats> getSpecificationExecutor() {
        return repository;
    }
}
