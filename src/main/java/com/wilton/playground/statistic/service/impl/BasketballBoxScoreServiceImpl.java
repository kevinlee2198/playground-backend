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
import com.wilton.playground.statistic.domain.basketball.BasketballBoxScore;
import com.wilton.playground.statistic.domain.basketball.GenericShotGroup;
import com.wilton.playground.statistic.listener.dto.BasketballScoreChangeApplicationEvent;
import com.wilton.playground.statistic.repository.BasketballBoxScoreRepository;
import com.wilton.playground.statistic.service.BasketballBoxScoreService;
import com.wilton.playground.statistic.service.dto.BasketballBoxScoreSaveRequest;
import com.wilton.playground.statistic.service.dto.StatisticEntityId;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.service.BlockedUserContext;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.List;
import java.util.Set;
import org.apache.commons.collections4.CollectionUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class BasketballBoxScoreServiceImpl
        extends AbstractStatisticService<BasketballBoxScore, BasketballBoxScoreSaveRequest>
        implements BasketballBoxScoreService {
    private static final String BASKETBALL_BOX_SCORE_RESOURCE_NAME = "basketball-box-score";

    private final BasketballBoxScoreRepository basketballBoxScoreRepository;
    private final ApplicationEventPublisher publisher; // todo - switch the an external queue

    @PersistenceContext
    private EntityManager entityManager;

    @Autowired
    public BasketballBoxScoreServiceImpl(
            BasketballBoxScoreRepository basketballBoxScoreRepository,
            GameService gameService,
            GameParticipantService gameParticipantService,
            PlayerRepository playerRepository,
            ApplicationEventPublisher publisher,
            PermissionService permissionService,
            GameParticipantUserIdResolver gameParticipantUserIdResolver,
            GameOwnershipResolver gameOwnershipResolver) {
        super(
                BASKETBALL_BOX_SCORE_RESOURCE_NAME,
                SportType.BASKETBALL,
                gameService,
                gameParticipantService,
                playerRepository,
                permissionService,
                gameParticipantUserIdResolver,
                gameOwnershipResolver);
        this.basketballBoxScoreRepository = basketballBoxScoreRepository;
        this.publisher = publisher;
    }

    @Override
    @Transactional(readOnly = true)
    public Window<BasketballBoxScore> getBoxScores(
            Set<Long> gameIds,
            Set<Long> playerIds,
            Scrollable scrollable,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        return super.getStatistics(gameIds, playerIds, scrollable, principal, blockedUserContext);
    }

    @Override
    @Transactional
    public BasketballBoxScore saveBoxScore(
            BasketballBoxScoreSaveRequest request,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        List<BasketballBoxScore> boxScoreToSave =
                super.convertSaveRequestsToEntities(Set.of(request), principal, blockedUserContext);
        BasketballBoxScore boxScore = basketballBoxScoreRepository.save(boxScoreToSave.getFirst());

        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                publisher.publishEvent(new BasketballScoreChangeApplicationEvent(
                        boxScore.getGame().getId(), List.of(boxScore.getId())));
            }
        });
        return boxScore;
    }

    @Override
    @Transactional
    public List<BasketballBoxScore> saveBoxScores(
            Set<BasketballBoxScoreSaveRequest> requests,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        List<BasketballBoxScore> boxScoresToSave =
                super.convertSaveRequestsToEntities(requests, principal, blockedUserContext);
        List<BasketballBoxScore> boxScores = basketballBoxScoreRepository.saveAll(boxScoresToSave);

        List<Long> boxScoreIds =
                boxScores.stream().map(BasketballBoxScore::getId).toList();
        Long gameId = boxScores.getFirst().getGame().getId();
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                publisher.publishEvent(new BasketballScoreChangeApplicationEvent(gameId, boxScoreIds));
            }
        });

        return boxScores;
    }

    @Override
    @Transactional
    public List<BasketballBoxScore> deleteBoxScores(
            Set<Long> gameIds, Set<Long> playerIds, PlaygroundPrincipal principal) {
        return super.deleteStatistics(gameIds, playerIds, principal);
    }

    @Override
    protected List<BasketballBoxScore> findAllByGameAndPlayerIdPairs(Set<StatisticEntityId> idsToFind) {
        Specification<BasketballBoxScore> scoreSpecification = gameAndPlayerPairSpec(idsToFind);
        return basketballBoxScoreRepository.findAll(scoreSpecification);
    }

    @Override
    protected BasketballBoxScore createNewStatisticEntity(BasketballBoxScoreSaveRequest req, Game game, Player player) {
        BasketballBoxScore basketballBoxScore = new BasketballBoxScore();
        basketballBoxScore.setPlayer(player);
        basketballBoxScore.setGame(game);

        GenericShotGroup threePointers = new GenericShotGroup(
                req.getThreePointersMade().value(),
                req.getThreePointersAttempted().value());
        basketballBoxScore.setThreePointers(threePointers);

        GenericShotGroup twoPointers = new GenericShotGroup(
                req.getTwoPointersMade().value(), req.getTwoPointersAttempted().value());
        basketballBoxScore.setTwoPointers(twoPointers);

        GenericShotGroup freeThrows = new GenericShotGroup(
                req.getFreeThrowsMade().value(), req.getFreeThrowsAttempted().value());
        basketballBoxScore.setFreeThrows(freeThrows);

        basketballBoxScore.setOffensiveRebounds(req.getOffensiveRebounds().value());
        basketballBoxScore.setDefensiveRebounds(req.getDefensiveRebounds().value());
        basketballBoxScore.setAssists(req.getAssists().value());
        basketballBoxScore.setSteals(req.getSteals().value());
        basketballBoxScore.setBlocks(req.getBlocks().value());
        basketballBoxScore.setTurnovers(req.getTurnovers().value());
        basketballBoxScore.setPersonalFouls(req.getPersonalFouls().value());

        basketballBoxScore.calculatePoints();
        basketballBoxScore.calculateFieldGoals();
        basketballBoxScore.calculateTotalRebounds();
        return basketballBoxScore;
    }

    @Override
    protected BasketballBoxScore updateStatisticEntity(BasketballBoxScore entity, BasketballBoxScoreSaveRequest req) {
        callIfNotOmitted(
                req.getTwoPointersMade(), made -> entity.getTwoPointers().setMade(made));
        callIfNotOmitted(
                req.getTwoPointersAttempted(),
                attempted -> entity.getTwoPointers().setAttempted(attempted));
        callIfNotOmitted(
                req.getThreePointersMade(), made -> entity.getThreePointers().setMade(made));
        callIfNotOmitted(
                req.getThreePointersAttempted(),
                attempted -> entity.getThreePointers().setAttempted(attempted));
        callIfNotOmitted(req.getFreeThrowsMade(), made -> entity.getFreeThrows().setMade(made));
        callIfNotOmitted(
                req.getFreeThrowsAttempted(),
                attempted -> entity.getFreeThrows().setAttempted(attempted));
        callIfNotOmitted(req.getOffensiveRebounds(), entity::setOffensiveRebounds);
        callIfNotOmitted(req.getDefensiveRebounds(), entity::setDefensiveRebounds);
        callIfNotOmitted(req.getAssists(), entity::setAssists);
        callIfNotOmitted(req.getSteals(), entity::setSteals);
        callIfNotOmitted(req.getBlocks(), entity::setBlocks);
        callIfNotOmitted(req.getTurnovers(), entity::setTurnovers);
        callIfNotOmitted(req.getPersonalFouls(), entity::setPersonalFouls);

        entity.calculatePoints();
        entity.calculateFieldGoals();
        entity.calculateTotalRebounds();
        return entity;
    }

    @Override
    protected void deleteEntities(List<Long> ids) {
        basketballBoxScoreRepository.deleteAllByIdInBatch(ids);

        basketballBoxScoreRepository.flush();
        entityManager.clear();
    }

    @Override
    protected Window<BasketballBoxScore> fetchFromDb(Set<Long> gameIds, Set<Long> playerIds, Scrollable scrollable) {
        if (!CollectionUtils.isEmpty(gameIds) && !CollectionUtils.isEmpty(playerIds)) {
            return basketballBoxScoreRepository.findAllByGame_IdInAndPlayer_IdIn(
                    gameIds, playerIds, scrollable.position(), scrollable.limit(), scrollable.sort());
        } else if (CollectionUtils.isEmpty(gameIds)) {
            return basketballBoxScoreRepository.findAllByPlayer_IdIn(
                    playerIds, scrollable.position(), scrollable.limit(), scrollable.sort());
        } else {
            return basketballBoxScoreRepository.findAllByGame_IdIn(
                    gameIds, scrollable.position(), scrollable.limit(), scrollable.sort());
        }
    }
}
