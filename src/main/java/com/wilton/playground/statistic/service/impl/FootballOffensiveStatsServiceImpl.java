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
import com.wilton.playground.statistic.domain.football.FootballOffensiveStats;
import com.wilton.playground.statistic.repository.FootballOffensiveStatsRepository;
import com.wilton.playground.statistic.service.FootballOffensiveStatsService;
import com.wilton.playground.statistic.service.dto.FootballOffensiveStatsSaveRequest;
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
public class FootballOffensiveStatsServiceImpl
        extends AbstractStatisticService<FootballOffensiveStats, FootballOffensiveStatsSaveRequest>
        implements FootballOffensiveStatsService {

    private static final String RESOURCE_NAME = "football-offensive-stats";

    private final FootballOffensiveStatsRepository repository;

    @PersistenceContext
    private EntityManager entityManager;

    @Autowired
    public FootballOffensiveStatsServiceImpl(
            FootballOffensiveStatsRepository repository,
            GameService gameService,
            GameParticipantService gameParticipantService,
            PlayerRepository playerRepository,
            PermissionService permissionService,
            GameParticipantUserIdResolver gameParticipantUserIdResolver,
            GameOwnershipResolver gameOwnershipResolver) {
        super(
                RESOURCE_NAME,
                SportType.FOOTBALL,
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
    public Window<FootballOffensiveStats> getStats(
            Set<Long> gameIds,
            Set<Long> playerIds,
            Scrollable scrollable,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        return super.getStatistics(gameIds, playerIds, scrollable, principal, blockedUserContext);
    }

    @Override
    @Transactional
    public FootballOffensiveStats saveStats(
            FootballOffensiveStatsSaveRequest request,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        List<FootballOffensiveStats> toSave =
                super.convertSaveRequestsToEntities(Set.of(request), principal, blockedUserContext);
        return repository.save(toSave.getFirst());
    }

    @Override
    @Transactional
    public List<FootballOffensiveStats> saveStatsBulk(
            Set<FootballOffensiveStatsSaveRequest> requests,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        List<FootballOffensiveStats> toSave =
                super.convertSaveRequestsToEntities(requests, principal, blockedUserContext);
        return repository.saveAll(toSave);
    }

    @Override
    @Transactional
    public List<FootballOffensiveStats> deleteStats(
            Set<Long> gameIds, Set<Long> playerIds, PlaygroundPrincipal principal) {
        return super.deleteStatistics(gameIds, playerIds, principal);
    }

    @Override
    protected List<FootballOffensiveStats> findAllByGameAndPlayerIdPairs(Set<StatisticEntityId> idsToFind) {
        Specification<FootballOffensiveStats> spec = gameAndPlayerPairSpec(idsToFind);
        return repository.findAll(spec);
    }

    @Override
    protected FootballOffensiveStats createNewStatisticEntity(
            FootballOffensiveStatsSaveRequest req, Game game, Player player) {
        FootballOffensiveStats entity = new FootballOffensiveStats();
        entity.setPlayer(player);
        entity.setGame(game);
        entity.setCompletions(req.getCompletions().value());
        entity.setPassAttempts(req.getPassAttempts().value());
        entity.setPassingYards(req.getPassingYards().value());
        entity.setPassingTouchdowns(req.getPassingTouchdowns().value());
        entity.setInterceptionsThrown(req.getInterceptionsThrown().value());
        entity.setSacksTaken(req.getSacksTaken().value());
        entity.setSackYardsLost(req.getSackYardsLost().value());
        entity.setRushAttempts(req.getRushAttempts().value());
        entity.setRushingYards(req.getRushingYards().value());
        entity.setRushingTouchdowns(req.getRushingTouchdowns().value());
        entity.setFumbles(req.getFumbles().value());
        entity.setFumblesLost(req.getFumblesLost().value());
        entity.setReceptions(req.getReceptions().value());
        entity.setTargets(req.getTargets().value());
        entity.setReceivingYards(req.getReceivingYards().value());
        entity.setReceivingTouchdowns(req.getReceivingTouchdowns().value());
        return entity;
    }

    @Override
    protected FootballOffensiveStats updateStatisticEntity(
            FootballOffensiveStats entity, FootballOffensiveStatsSaveRequest req) {
        callIfNotOmitted(req.getCompletions(), entity::setCompletions);
        callIfNotOmitted(req.getPassAttempts(), entity::setPassAttempts);
        callIfNotOmitted(req.getPassingYards(), entity::setPassingYards);
        callIfNotOmitted(req.getPassingTouchdowns(), entity::setPassingTouchdowns);
        callIfNotOmitted(req.getInterceptionsThrown(), entity::setInterceptionsThrown);
        callIfNotOmitted(req.getSacksTaken(), entity::setSacksTaken);
        callIfNotOmitted(req.getSackYardsLost(), entity::setSackYardsLost);
        callIfNotOmitted(req.getRushAttempts(), entity::setRushAttempts);
        callIfNotOmitted(req.getRushingYards(), entity::setRushingYards);
        callIfNotOmitted(req.getRushingTouchdowns(), entity::setRushingTouchdowns);
        callIfNotOmitted(req.getFumbles(), entity::setFumbles);
        callIfNotOmitted(req.getFumblesLost(), entity::setFumblesLost);
        callIfNotOmitted(req.getReceptions(), entity::setReceptions);
        callIfNotOmitted(req.getTargets(), entity::setTargets);
        callIfNotOmitted(req.getReceivingYards(), entity::setReceivingYards);
        callIfNotOmitted(req.getReceivingTouchdowns(), entity::setReceivingTouchdowns);
        return entity;
    }

    @Override
    protected void deleteEntities(List<Long> ids) {
        repository.deleteAllByIdInBatch(ids);
        repository.flush();
        entityManager.clear();
    }

    @Override
    protected JpaSpecificationExecutor<FootballOffensiveStats> getSpecificationExecutor() {
        return repository;
    }

    @Override
    protected Window<FootballOffensiveStats> fetchFromDb(
            Set<Long> gameIds, Set<Long> playerIds, Scrollable scrollable) {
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
