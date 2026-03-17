package com.wilton.playground.core.listener;

import com.wilton.playground.common.core.ParticipationType;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.notification.NotificationTemplate;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.IndividualParticipant;
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.listener.dto.GameFinishedApplicationEvent;
import com.wilton.playground.core.listener.dto.GameStartedApplicationEvent;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.LivestreamService;
import com.wilton.playground.notification.service.NotificationService;
import com.wilton.playground.notification.service.dto.CreateNotificationRequest;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;

@Component
public class GameNotificationListener {
    private static final Logger log = LoggerFactory.getLogger(GameNotificationListener.class);

    private final GameService gameService;
    private final GameMetadataService gameMetadataService;
    private final GameParticipantService gameParticipantService;
    private final NotificationService notificationService;
    private final PlaygroundUserService playgroundUserService;
    private final LivestreamService livestreamService;

    @Autowired
    public GameNotificationListener(
            GameService gameService,
            GameMetadataService gameMetadataService,
            GameParticipantService gameParticipantService,
            NotificationService notificationService,
            PlaygroundUserService playgroundUserService,
            LivestreamService livestreamService) {
        this.gameService = gameService;
        this.gameMetadataService = gameMetadataService;
        this.gameParticipantService = gameParticipantService;
        this.notificationService = notificationService;
        this.playgroundUserService = playgroundUserService;
        this.livestreamService = livestreamService;
    }

    @Async
    @EventListener
    @Transactional
    public void onGameStart(GameStartedApplicationEvent event) {
        Game game = gameService.getGameStrict(event.id(), SecurityUtil.getSystemUser());
        ParticipationType participationType =
                gameMetadataService.getGameMetadata(game).getParticipationType();

        switch (participationType) {
            case TEAM -> sendNotificationsToTeamInstances(game);
            case INDIVIDUAL -> sendNotificationsToIndividuals(game);
        }
    }

    private void sendNotificationsToTeamInstances(Game game) {
        Set<Long> teamInstanceIds =
                game.getTeamInstances().stream().map(TeamInstance::getId).collect(Collectors.toSet());
        if (CollectionUtils.isEmpty(teamInstanceIds)) {
            return;
        }

        Map<Long, List<Player>> playersInTeamInstances =
                gameParticipantService.getPlayersInTeamInstances(teamInstanceIds, SecurityUtil.getSystemUser());

        if (CollectionUtils.isEmpty(playersInTeamInstances)) {
            return;
        }

        Set<Long> playerIds = playersInTeamInstances.values().stream()
                .flatMap(Collection::stream)
                .map(Player::getId)
                .collect(Collectors.toSet());

        if (CollectionUtils.isEmpty(playerIds)) {
            return;
        }

        Window<PlaygroundUser> playgroundUsers = playgroundUserService.getUsersFromPlayerIds(
                playerIds,
                new Scrollable(ScrollPosition.offset(), Limit.of(playerIds.size()), Sort.unsorted()),
                SecurityUtil.getSystemUser());

        sendNotificationsToUsers(game, playgroundUsers);
    }

    private void sendNotificationsToIndividuals(Game game) {
        Set<Long> playerIds = game.getIndividualParticipants().stream()
                .map(IndividualParticipant::getPlayer)
                .map(Player::getId)
                .collect(Collectors.toSet());

        Window<PlaygroundUser> playgroundUsers = playgroundUserService.getUsersFromPlayerIds(
                playerIds,
                new Scrollable(ScrollPosition.offset(), Limit.of(playerIds.size()), Sort.unsorted()),
                SecurityUtil.getSystemUser());

        sendNotificationsToUsers(game, playgroundUsers);
    }

    private void sendNotificationsToUsers(Game game, Window<PlaygroundUser> playgroundUsers) {
        List<CreateNotificationRequest> requests = playgroundUsers.stream()
                .map(user -> CreateNotificationRequest.builder()
                        .recipientId(user.getId())
                        .template(NotificationTemplate.GAME_STARTED)
                        .tokenMap(Map.of("gameId", game.getId()))
                        .build())
                .toList();

        notificationService.createNotification(requests, SecurityUtil.getSystemUser());
    }

    @Async
    @EventListener
    @Transactional
    public void onGameEnd(GameFinishedApplicationEvent event) {
        log.info("Game finished: {}", event.id());
        livestreamService.endLivestreamsByGame(event.id(), SecurityUtil.getSystemUser());
    }
}
