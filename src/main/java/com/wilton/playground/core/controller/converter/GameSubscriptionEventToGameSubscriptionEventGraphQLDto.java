package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.event.BasketballStatsSavedEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameCancelledEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameEndedEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameParticipantAddedEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameParticipantRemovedEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameResultChangedEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameResultsFinalizedEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameResultsUnfinalizedEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameScoreUpdatedEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameStartedEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameSubscriptionEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameSubscriptionStartedEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameUpdatedEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.TeamRosterUpdatedEventGraphQLDto;
import com.wilton.playground.core.service.dto.event.BasketballStatsSavedEvent;
import com.wilton.playground.core.service.dto.event.GameCancelledEvent;
import com.wilton.playground.core.service.dto.event.GameEndedEvent;
import com.wilton.playground.core.service.dto.event.GameParticipantAddedEvent;
import com.wilton.playground.core.service.dto.event.GameParticipantRemovedEvent;
import com.wilton.playground.core.service.dto.event.GameResultChangedEvent;
import com.wilton.playground.core.service.dto.event.GameResultsFinalizedEvent;
import com.wilton.playground.core.service.dto.event.GameResultsUnfinalizedEvent;
import com.wilton.playground.core.service.dto.event.GameScoreUpdatedEvent;
import com.wilton.playground.core.service.dto.event.GameStartedEvent;
import com.wilton.playground.core.service.dto.event.GameSubscriptionEvent;
import com.wilton.playground.core.service.dto.event.GameSubscriptionStartedEvent;
import com.wilton.playground.core.service.dto.event.GameUpdatedEvent;
import com.wilton.playground.core.service.dto.event.TeamRosterUpdatedEvent;
import org.springframework.core.convert.converter.Converter;

public class GameSubscriptionEventToGameSubscriptionEventGraphQLDto
        implements Converter<GameSubscriptionEvent, GameSubscriptionEventGraphQLDto> {
    @Override
    public GameSubscriptionEventGraphQLDto convert(GameSubscriptionEvent source) {
        return switch (source) {
            case GameSubscriptionStartedEvent e ->
                new GameSubscriptionStartedEventGraphQLDto(e.gameId(), e.occurredAt());
            case GameStartedEvent e -> new GameStartedEventGraphQLDto(e.gameId(), e.occurredAt());
            case GameEndedEvent e -> new GameEndedEventGraphQLDto(e.gameId(), e.occurredAt());
            case GameResultsFinalizedEvent e -> new GameResultsFinalizedEventGraphQLDto(e.gameId(), e.occurredAt());
            case GameResultsUnfinalizedEvent e -> new GameResultsUnfinalizedEventGraphQLDto(e.gameId(), e.occurredAt());
            case GameResultChangedEvent e -> new GameResultChangedEventGraphQLDto(e.gameId(), e.occurredAt());
            case GameCancelledEvent e -> new GameCancelledEventGraphQLDto(e.gameId(), e.occurredAt());
            case GameScoreUpdatedEvent e ->
                new GameScoreUpdatedEventGraphQLDto(
                        e.gameId(), e.occurredAt(), e.participantId(), e.participationType());
            case GameParticipantAddedEvent e ->
                new GameParticipantAddedEventGraphQLDto(
                        e.gameId(), e.occurredAt(), e.participantId(), e.participationType());
            case GameParticipantRemovedEvent e ->
                new GameParticipantRemovedEventGraphQLDto(e.gameId(), e.occurredAt(), e.participantId());
            case TeamRosterUpdatedEvent e ->
                new TeamRosterUpdatedEventGraphQLDto(e.gameId(), e.occurredAt(), e.teamInstanceId());
            case GameUpdatedEvent e -> new GameUpdatedEventGraphQLDto(e.gameId(), e.occurredAt());
            case BasketballStatsSavedEvent e ->
                new BasketballStatsSavedEventGraphQLDto(e.gameId(), e.occurredAt(), e.statisticIds());
        };
    }
}
