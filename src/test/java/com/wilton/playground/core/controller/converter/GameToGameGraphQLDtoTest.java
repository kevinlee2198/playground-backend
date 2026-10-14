package com.wilton.playground.core.controller.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.wilton.playground.common.domain.geo.Location;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.StatEntryMode;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class GameToGameGraphQLDtoTest {

    private final GameToGameGraphQLDto converter = new GameToGameGraphQLDto();

    @Test
    void convert_mapsVisibility() {
        Game game = createGame();
        game.setVisibility(GameVisibility.PROTECTED);

        GameGraphQLDto result = converter.convert(game);

        assertNotNull(result);
        assertEquals(GameVisibility.PROTECTED, result.getVisibility());
    }

    @Test
    void convert_mapsGameStatusFinalized() {
        Game game = createGame();
        game.setGameStatus(GameStatus.FINALIZED);

        GameGraphQLDto result = converter.convert(game);

        assertNotNull(result);
        assertEquals(GameStatus.FINALIZED, result.getGameStatus());
    }

    @Test
    void convert_mapsStatEntryMode() {
        Game game = createGame();
        game.setStatEntryMode(StatEntryMode.SELF_REPORT);

        GameGraphQLDto result = converter.convert(game);

        assertNotNull(result);
        assertEquals(StatEntryMode.SELF_REPORT, result.getStatEntryMode());
    }

    @Test
    void convert_mapsSourceSeriesFields() {
        Game game = createGame();
        game.setSourceSeriesId(77L);
        game.setSourceOccurrenceDate(LocalDate.of(2026, 5, 5));

        GameGraphQLDto result = converter.convert(game);

        assertNotNull(result);
        assertEquals(77L, result.getSourceSeriesId());
        assertEquals(LocalDate.of(2026, 5, 5), result.getSourceOccurrenceDate());
    }

    @Test
    void convert_mapsAllCoreFields() {
        Game game = createGame();
        Location location = new Location();
        location.setId(42L);
        game.setLocation(location);

        GameGraphQLDto result = converter.convert(game);

        assertNotNull(result);
        assertEquals(1L, result.getId());
        assertEquals(GameStatus.SCHEDULED, result.getGameStatus());
        assertEquals(SportType.BASKETBALL, result.getSportType());
        assertEquals(Instant.parse("2025-06-01T12:00:00Z"), result.getStartDate());
        assertNull(result.getEndDate());
        assertEquals(GameVisibility.PUBLIC, result.getVisibility());
        assertEquals(StatEntryMode.OPEN, result.getStatEntryMode());
        assertEquals(42L, result.getLocationId());
    }

    private Game createGame() {
        Game game = new Game();
        game.setId(1L);
        game.setSportType(SportType.BASKETBALL);
        game.setGameStatus(GameStatus.SCHEDULED);
        game.setVisibility(GameVisibility.PUBLIC);
        game.setStatEntryMode(StatEntryMode.OPEN);
        game.setStartDate(Instant.parse("2025-06-01T12:00:00Z"));
        return game;
    }
}
