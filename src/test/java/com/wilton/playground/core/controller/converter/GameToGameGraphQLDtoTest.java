package com.wilton.playground.core.controller.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wilton.playground.common.domain.geo.Location;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.GameRecordingGraphQLDto;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameOrigin;
import com.wilton.playground.core.domain.StatEntryMode;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class GameToGameGraphQLDtoTest {

    private final GameToGameGraphQLDto converter = new GameToGameGraphQLDto();

    @Test
    void convert_mapsRevision() {
        Game game = createGame();
        ReflectionTestUtils.setField(game, "revision", 7L);

        assertEquals(7L, converter.convert(game).getRevision());
    }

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

    @Test
    void convert_loggedGame_mapsOriginStartDayScoreRecordedAndRecording() {
        Game game = createGame();
        game.setOrigin(GameOrigin.LOGGED);
        game.setStartDay(LocalDate.of(2025, 6, 1));
        game.setScoreRecorded(false);
        game.setResultRecordedAt(Instant.parse("2025-06-02T08:30:00Z"));
        game.setResultRecordedById(9L);

        GameGraphQLDto result = converter.convert(game);

        assertNotNull(result);
        assertEquals(GameOrigin.LOGGED, result.getOrigin());
        assertEquals(LocalDate.of(2025, 6, 1), result.getStartDay());
        assertFalse(result.isScoreRecorded());
        assertEquals(new GameRecordingGraphQLDto(1L, 9L, Instant.parse("2025-06-02T08:30:00Z")), result.getRecording());
    }

    @Test
    void convert_recordedGameWhoseRecorderWasDeleted_keepsTheRecordingWithANullRecorder() {
        Game game = createGame();
        game.setOrigin(GameOrigin.LOGGED);
        game.setResultRecordedAt(Instant.parse("2025-06-02T08:30:00Z"));
        game.setResultRecordedById(null);

        GameGraphQLDto result = converter.convert(game);

        assertNotNull(result);
        assertEquals(
                new GameRecordingGraphQLDto(1L, null, Instant.parse("2025-06-02T08:30:00Z")), result.getRecording());
    }

    @Test
    void convert_plannedGame_hasNoRecording_andScoreRecorded() {
        GameGraphQLDto result = converter.convert(createGame());

        assertNotNull(result);
        assertEquals(GameOrigin.PLANNED, result.getOrigin());
        assertNull(result.getStartDay());
        assertTrue(result.isScoreRecorded());
        assertNull(result.getRecording());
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
