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
import com.wilton.playground.statistic.domain.pickleball.PickleballStatistics;
import com.wilton.playground.statistic.repository.PickleballStatisticsRepository;
import com.wilton.playground.statistic.service.PickleballStatisticsService;
import com.wilton.playground.statistic.service.dto.PickleballStatisticsSaveRequest;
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
public class PickleballStatisticsServiceImpl
        extends AbstractStatisticService<PickleballStatistics, PickleballStatisticsSaveRequest>
        implements PickleballStatisticsService {
    private static final String PICKLEBALL_STATISTICS_RESOURCE_NAME = "pickleball-statistics";

    private final PickleballStatisticsRepository pickleballStatisticsRepository;

    @PersistenceContext
    private EntityManager entityManager;

    @Autowired
    public PickleballStatisticsServiceImpl(
            PickleballStatisticsRepository pickleballStatisticsRepository,
            GameService gameService,
            GameParticipantService gameParticipantService,
            PlayerRepository playerRepository,
            PermissionService permissionService,
            GameParticipantUserIdResolver gameParticipantUserIdResolver,
            GameOwnershipResolver gameOwnershipResolver) {
        super(
                PICKLEBALL_STATISTICS_RESOURCE_NAME,
                SportType.PICKLEBALL,
                gameService,
                gameParticipantService,
                playerRepository,
                permissionService,
                gameParticipantUserIdResolver,
                gameOwnershipResolver);
        this.pickleballStatisticsRepository = pickleballStatisticsRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public Window<PickleballStatistics> getStatistics(
            Set<Long> gameIds,
            Set<Long> playerIds,
            Scrollable scrollable,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        return super.getStatistics(gameIds, playerIds, scrollable, principal, blockedUserContext);
    }

    @Override
    @Transactional
    public PickleballStatistics saveStatistics(
            PickleballStatisticsSaveRequest request,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        List<PickleballStatistics> toSave =
                super.convertSaveRequestsToEntities(Set.of(request), principal, blockedUserContext);
        return pickleballStatisticsRepository.save(toSave.getFirst());
    }

    @Override
    @Transactional
    public List<PickleballStatistics> saveStatisticsBulk(
            Set<PickleballStatisticsSaveRequest> requests,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        List<PickleballStatistics> toSave =
                super.convertSaveRequestsToEntities(requests, principal, blockedUserContext);
        return pickleballStatisticsRepository.saveAll(toSave);
    }

    @Override
    @Transactional
    public List<PickleballStatistics> deleteStatistics(
            Set<Long> gameIds, Set<Long> playerIds, PlaygroundPrincipal principal) {
        return super.deleteStatistics(gameIds, playerIds, principal);
    }

    @Override
    protected List<PickleballStatistics> findAllByGameAndPlayerIdPairs(Set<StatisticEntityId> idsToFind) {
        Specification<PickleballStatistics> spec = gameAndPlayerPairSpec(idsToFind);
        return pickleballStatisticsRepository.findAll(spec);
    }

    @Override
    protected PickleballStatistics createNewStatisticEntity(
            PickleballStatisticsSaveRequest req, Game game, Player player) {
        PickleballStatistics stats = new PickleballStatistics();
        stats.setPlayer(player);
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
    protected PickleballStatistics updateStatisticEntity(
            PickleballStatistics entity, PickleballStatisticsSaveRequest req) {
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
        pickleballStatisticsRepository.deleteAllByIdInBatch(ids);
        pickleballStatisticsRepository.flush();
        entityManager.clear();
    }

    @Override
    protected JpaSpecificationExecutor<PickleballStatistics> getSpecificationExecutor() {
        return pickleballStatisticsRepository;
    }

    @Override
    protected Window<PickleballStatistics> fetchFromDb(Set<Long> gameIds, Set<Long> playerIds, Scrollable scrollable) {
        if (!CollectionUtils.isEmpty(gameIds) && !CollectionUtils.isEmpty(playerIds)) {
            return pickleballStatisticsRepository.findAllByGame_IdInAndPlayer_IdIn(
                    gameIds, playerIds, scrollable.position(), scrollable.limit(), scrollable.sort());
        } else if (CollectionUtils.isEmpty(gameIds)) {
            return pickleballStatisticsRepository.findAllByPlayer_IdIn(
                    playerIds, scrollable.position(), scrollable.limit(), scrollable.sort());
        } else {
            return pickleballStatisticsRepository.findAllByGame_IdIn(
                    gameIds, scrollable.position(), scrollable.limit(), scrollable.sort());
        }
    }
}
