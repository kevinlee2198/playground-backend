package com.wilton.playground.core.listener;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.IndividualParticipant;
import com.wilton.playground.core.domain.ParticipationType;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.dto.event.GameStartedEvent;
import com.wilton.playground.core.service.dto.event.GameStartedNotificationEvent;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Window;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;

@Component
class GameNotificationListener {
    private final GameService gameService;
    private final GameMetadataService gameMetadataService;
    private final GameParticipantService gameParticipantService;
    private final ApplicationEventPublisher applicationEventPublisher;
    private final PlaygroundUserService playgroundUserService;

    @Autowired
    GameNotificationListener(
            GameService gameService,
            GameMetadataService gameMetadataService,
            GameParticipantService gameParticipantService,
            ApplicationEventPublisher applicationEventPublisher,
            PlaygroundUserService playgroundUserService) {
        this.gameService = gameService;
        this.gameMetadataService = gameMetadataService;
        this.gameParticipantService = gameParticipantService;
        this.applicationEventPublisher = applicationEventPublisher;
        this.playgroundUserService = playgroundUserService;
    }

    @ApplicationModuleListener
    public void onGameStart(GameStartedEvent event) {
        Game game = gameService.getGameStrict(event.gameId(), SecurityUtil.getSystemUser());
        ParticipationType participationType =
                gameMetadataService.getGameMetadata(game).getParticipationType();

        switch (participationType) {
            case TEAM -> sendNotificationsToTeamInstances(event, game);
            case INDIVIDUAL -> sendNotificationsToIndividuals(event, game);
        }
    }

    private void sendNotificationsToTeamInstances(GameStartedEvent event, Game game) {
        Set<Long> teamInstanceIds =
                game.getTeamInstances().stream().map(TeamInstance::getId).collect(Collectors.toSet());
        if (CollectionUtils.isEmpty(teamInstanceIds)) {
            return;
        }

        Map<Long, List<PlaygroundUser>> rosterInTeamInstances =
                gameParticipantService.getRosterInTeamInstances(teamInstanceIds, SecurityUtil.getSystemUser());

        if (CollectionUtils.isEmpty(rosterInTeamInstances)) {
            return;
        }

        Set<Long> userIds = rosterInTeamInstances.values().stream()
                .flatMap(Collection::stream)
                .map(PlaygroundUser::getId)
                .collect(Collectors.toSet());

        sendNotificationsToUsers(event, userIds);
    }

    private void sendNotificationsToIndividuals(GameStartedEvent event, Game game) {
        Set<Long> userIds = game.getIndividualParticipants().stream()
                .map(IndividualParticipant::getUserId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        sendNotificationsToUsers(event, userIds);
    }

    private void sendNotificationsToUsers(GameStartedEvent event, Set<Long> userIds) {
        if (userIds.isEmpty()) {
            return;
        }

        Window<PlaygroundUser> playgroundUsers = playgroundUserService.getUsers(
                userIds, Scrollable.ofSize(userIds.size()), SecurityUtil.getSystemUser());

        List<Long> recipientIds =
                playgroundUsers.stream().map(PlaygroundUser::getId).toList();

        if (recipientIds.isEmpty()) {
            return;
        }
        applicationEventPublisher.publishEvent(
                new GameStartedNotificationEvent(event.eventId(), event.gameId(), recipientIds));
    }
}
