package com.wilton.playground.core.controller.converter;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.core.controller.dto.event.GameChangedEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameSubscriptionStartedEventGraphQLDto;
import com.wilton.playground.core.service.dto.event.GameChangedEvent;
import com.wilton.playground.core.service.dto.event.GameSubscriptionStartedEvent;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class GameSubscriptionEventToGameSubscriptionEventGraphQLDtoTest {
    private final GameSubscriptionEventToGameSubscriptionEventGraphQLDto converter =
            new GameSubscriptionEventToGameSubscriptionEventGraphQLDto();

    @Test
    void convertsGameSubscriptionStartedEvent() {
        var occurredAt = Instant.now();
        assertThat(converter.convert(new GameSubscriptionStartedEvent(1L, occurredAt)))
                .isEqualTo(new GameSubscriptionStartedEventGraphQLDto(1L, occurredAt));
    }

    @Test
    void convertsGameChangedEvent() {
        var occurredAt = Instant.now();
        assertThat(converter.convert(new GameChangedEvent(1L, occurredAt)))
                .isEqualTo(new GameChangedEventGraphQLDto(1L, occurredAt));
    }
}
