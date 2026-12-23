package com.wilton.playground.core.controller.converter;

import static org.assertj.core.api.Assertions.assertThat;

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
import com.wilton.playground.core.controller.dto.event.GameSubscriptionStartedEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.GameUpdatedEventGraphQLDto;
import com.wilton.playground.core.controller.dto.event.TeamRosterUpdatedEventGraphQLDto;
import com.wilton.playground.core.domain.ParticipationType;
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
import com.wilton.playground.core.service.dto.event.GameSubscriptionStartedEvent;
import com.wilton.playground.core.service.dto.event.GameUpdatedEvent;
import com.wilton.playground.core.service.dto.event.TeamRosterUpdatedEvent;
import java.time.Instant;
import java.util.List;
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
    void convertsGameUpdatedEvent() {
        var occurredAt = Instant.now();
        assertThat(converter.convert(new GameUpdatedEvent(1L, occurredAt)))
                .isEqualTo(new GameUpdatedEventGraphQLDto(1L, occurredAt));
    }

    @Test
    void convertsGameStartedEvent() {
        var event = new GameStartedEvent(1L, Instant.now());
        var result = converter.convert(event);
        assertThat(result).isInstanceOf(GameStartedEventGraphQLDto.class);
        assertThat(result.gameId()).isEqualTo(1L);
    }

    @Test
    void convertsGameEndedEvent() {
        var event = new GameEndedEvent(1L, Instant.now());
        assertThat(converter.convert(event)).isInstanceOf(GameEndedEventGraphQLDto.class);
    }

    @Test
    void convertsGameResultsFinalizedEvent() {
        var event = new GameResultsFinalizedEvent(1L, Instant.now());
        assertThat(converter.convert(event)).isInstanceOf(GameResultsFinalizedEventGraphQLDto.class);
    }

    @Test
    void convertsGameResultsUnfinalizedEvent() {
        var event = new GameResultsUnfinalizedEvent(1L, Instant.now());
        assertThat(converter.convert(event)).isInstanceOf(GameResultsUnfinalizedEventGraphQLDto.class);
    }

    @Test
    void convertsGameResultChangedEvent() {
        var occurredAt = Instant.now();
        var result = converter.convert(new GameResultChangedEvent(1L, occurredAt));
        assertThat(result).isInstanceOf(GameResultChangedEventGraphQLDto.class);
        assertThat(result.gameId()).isEqualTo(1L);
        assertThat(result.occurredAt()).isEqualTo(occurredAt);
    }

    @Test
    void convertsGameScoreUpdatedEvent() {
        var event = new GameScoreUpdatedEvent(1L, Instant.now(), 10L, ParticipationType.TEAM);
        var result = converter.convert(event);
        assertThat(result).isInstanceOf(GameScoreUpdatedEventGraphQLDto.class);
        var dto = (GameScoreUpdatedEventGraphQLDto) result;
        assertThat(dto.participantId()).isEqualTo(10L);
        assertThat(dto.participationType()).isEqualTo(ParticipationType.TEAM);
    }

    @Test
    void convertsGameParticipantAddedEvent() {
        var event = new GameParticipantAddedEvent(1L, Instant.now(), 5L, ParticipationType.INDIVIDUAL);
        var result = converter.convert(event);
        assertThat(result).isInstanceOf(GameParticipantAddedEventGraphQLDto.class);
        var dto = (GameParticipantAddedEventGraphQLDto) result;
        assertThat(dto.participantId()).isEqualTo(5L);
        assertThat(dto.participationType()).isEqualTo(ParticipationType.INDIVIDUAL);
    }

    @Test
    void convertsGameParticipantRemovedEvent() {
        var event = new GameParticipantRemovedEvent(1L, Instant.now(), 5L);
        var result = converter.convert(event);
        assertThat(result).isInstanceOf(GameParticipantRemovedEventGraphQLDto.class);
        assertThat(((GameParticipantRemovedEventGraphQLDto) result).participantId())
                .isEqualTo(5L);
    }

    @Test
    void convertsTeamRosterUpdatedEvent() {
        var event = new TeamRosterUpdatedEvent(1L, Instant.now(), 3L);
        var result = converter.convert(event);
        assertThat(result).isInstanceOf(TeamRosterUpdatedEventGraphQLDto.class);
        assertThat(((TeamRosterUpdatedEventGraphQLDto) result).teamInstanceId()).isEqualTo(3L);
    }

    @Test
    void convertsBasketballStatsSavedEvent() {
        var event = new BasketballStatsSavedEvent(1L, Instant.now(), List.of(100L, 200L));
        var result = converter.convert(event);
        assertThat(result).isInstanceOf(BasketballStatsSavedEventGraphQLDto.class);
        assertThat(((BasketballStatsSavedEventGraphQLDto) result).statisticIds())
                .containsExactly(100L, 200L);
    }

    @Test
    void convertsGameCancelledEvent() {
        Instant occurredAt = Instant.parse("2026-05-01T18:00:00Z");
        assertThat(converter.convert(new GameCancelledEvent(1L, 2L, null, 3L, "r", occurredAt)))
                .isEqualTo(new GameCancelledEventGraphQLDto(1L, occurredAt));
    }
}
