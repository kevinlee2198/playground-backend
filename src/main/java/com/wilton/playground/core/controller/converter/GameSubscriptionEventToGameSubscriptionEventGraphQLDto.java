package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.event.GameChangedEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameSubscriptionEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameSubscriptionStartedEventGraphQLDto;
import com.wilton.playground.core.service.dto.event.GameChangedEvent;
import com.wilton.playground.core.service.dto.event.GameStatsChangedEvent;
import com.wilton.playground.core.service.dto.event.GameSubscriptionEvent;
import com.wilton.playground.core.service.dto.event.GameSubscriptionStartedEvent;
import org.springframework.core.convert.converter.Converter;

public class GameSubscriptionEventToGameSubscriptionEventGraphQLDto
        implements Converter<GameSubscriptionEvent, GameSubscriptionEventGraphQLDto> {
    @Override
    public GameSubscriptionEventGraphQLDto convert(GameSubscriptionEvent source) {
        return switch (source) {
            case GameSubscriptionStartedEvent e ->
                new GameSubscriptionStartedEventGraphQLDto(e.gameId(), e.occurredAt());
            case GameChangedEvent e -> new GameChangedEventGraphQLDto(e.gameId(), e.occurredAt());
            case GameStatsChangedEvent _ ->
                throw new IllegalArgumentException("The rows of a statistics event are read outside a conversion");
        };
    }
}
