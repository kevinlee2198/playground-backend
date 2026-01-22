package com.wilton.playground.statistic.listener;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.listener.dto.GameStartedEvent;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.dto.UpdateTeamInstanceRequest;
import com.wilton.playground.statistic.domain.InternalPointBasedGameTeamScore;
import com.wilton.playground.statistic.listener.dto.BasketballScoreChangeEvent;
import com.wilton.playground.statistic.repository.BasketballBoxScoreRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.apache.commons.collections4.MapUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.ArgumentValue;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

@Component
public class BasketballGameListener {
    private final BasketballBoxScoreRepository basketballBoxScoreRepository;
    private final GameParticipantService gameParticipantService;

    private static final Logger log = LoggerFactory.getLogger(BasketballGameListener.class);

    @Autowired
    public BasketballGameListener(
            BasketballBoxScoreRepository basketballBoxScoreRepository, GameParticipantService gameParticipantService) {
        this.basketballBoxScoreRepository = basketballBoxScoreRepository;
        this.gameParticipantService = gameParticipantService;
    }

    @Async // Run in background thread so user doesn't wait
    @EventListener // Standard listener is fine now!
    public void onScoreChange(BasketballScoreChangeEvent event) {
        Map<Long, InternalPointBasedGameTeamScore> scores =
                basketballBoxScoreRepository.findAllGameScores(Set.of(event.gameId())).stream()
                        .collect(Collectors.toMap(InternalPointBasedGameTeamScore::teamId, Function.identity()));

        Window<TeamInstance> teamInstances = gameParticipantService.getTeamInstancesByGameId(
                event.gameId(),
                new Scrollable(
                        ScrollPosition.offset(), Limit.of(10), Sort.by("id").ascending()));

        List<UpdateTeamInstanceRequest> updateRequests = new ArrayList<>();

        for (TeamInstance teamInstance : teamInstances) {
            Map<String, Object> attributes = MapUtils.emptyIfNull(teamInstance.getAttributes());
            Long existingPoints = (Long) attributes.get("points");
            Long newPoints = scores.get(teamInstance.getId()).totalPoints();
            if (Objects.equals(existingPoints, newPoints)) {
                continue;
            }

            attributes.put("points", scores.get(teamInstance.getId()).totalPoints());

            UpdateTeamInstanceRequest request = new UpdateTeamInstanceRequest();
            request.setId(teamInstance.getId());
            request.setAttributes(ArgumentValue.ofNullable(attributes));
            updateRequests.add(request);
        }

        gameParticipantService.updateTeamInstances(updateRequests, SecurityUtil.getSystemUser());
    }

    @Async // Run in background thread so user doesn't wait
    @EventListener
    public void onGameStart(GameStartedEvent event) {
        Window<TeamInstance> teamInstances = gameParticipantService.getTeamInstancesByGameId(
                event.id(),
                new Scrollable(
                        ScrollPosition.offset(), Limit.of(10), Sort.by("id").ascending()));

        List<UpdateTeamInstanceRequest> updateRequests = new ArrayList<>();

        for (TeamInstance teamInstance : teamInstances) {
            Map<String, Object> attributes = MapUtils.emptyIfNull(teamInstance.getAttributes());
            attributes.put("points", 0);

            UpdateTeamInstanceRequest request = new UpdateTeamInstanceRequest();
            request.setId(teamInstance.getId());
            request.setAttributes(ArgumentValue.ofNullable(attributes));
            updateRequests.add(request);
        }

        gameParticipantService.updateTeamInstances(updateRequests, SecurityUtil.getSystemUser());
    }
}
