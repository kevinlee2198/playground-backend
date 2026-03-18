package com.wilton.playground.core.controller.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wilton.playground.common.core.GameStatus;
import com.wilton.playground.common.core.GameVisibility;
import com.wilton.playground.common.core.SportType;
import com.wilton.playground.common.core.StatEntryMode;
import com.wilton.playground.common.domain.geo.Location;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.domain.Game;
import java.time.Instant;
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
    void convert_mapsResultsFinalized() {
        Game game = createGame();
        game.setResultsFinalized(true);

        GameGraphQLDto result = converter.convert(game);

        assertNotNull(result);
        assertTrue(result.isResultsFinalized());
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
        assertFalse(result.isResultsFinalized());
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
