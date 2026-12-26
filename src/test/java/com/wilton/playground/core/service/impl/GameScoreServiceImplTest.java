package com.wilton.playground.core.service.impl;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;

import com.wilton.playground.common.exception.InputNotAcceptedException;
import com.wilton.playground.common.exception.InvalidRequestException;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.ParticipationType;
import com.wilton.playground.core.domain.score.SetPoints;
import com.wilton.playground.core.domain.score.TennisSet;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.IndividualParticipantRepository;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import com.wilton.playground.core.repository.score.PointsScoreRepository;
import com.wilton.playground.core.repository.score.SetsScoreRepository;
import com.wilton.playground.core.repository.score.TennisScoreRepository;
import com.wilton.playground.core.service.GameActions;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameScoreService;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.dto.SideScoreEntry;
import com.wilton.playground.core.service.dto.SideScoreRequest;
import com.wilton.playground.core.service.dto.SideScoreRequest.Points;
import com.wilton.playground.core.service.dto.SideScoreRequest.Sets;
import com.wilton.playground.core.service.dto.SideScoreRequest.Tennis;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class GameScoreServiceImplTest {

    private static final Long FIRST = 1L;
    private static final Long SECOND = 2L;

    @Mock
    private GameRepository gameRepository;

    @Mock
    private TeamInstanceRepository teamInstanceRepository;

    @Mock
    private IndividualParticipantRepository individualParticipantRepository;

    @Mock
    private PointsScoreRepository pointsScoreRepository;

    @Mock
    private SetsScoreRepository setsScoreRepository;

    @Mock
    private TennisScoreRepository tennisScoreRepository;

    @Mock
    private GameWriteGate gameWriteGate;

    @Mock
    private GameActions gameActions;

    @Mock
    private GameMetadataService gameMetadataService;

    @Mock
    private GameEventPublisher gameEventPublisher;

    private AutoCloseable mocks;
    private GameScoreService service;

    @BeforeEach
    void setUp() {
        mocks = MockitoAnnotations.openMocks(this);
        service = new GameScoreServiceImpl(
                gameRepository,
                teamInstanceRepository,
                individualParticipantRepository,
                pointsScoreRepository,
                setsScoreRepository,
                tennisScoreRepository,
                gameWriteGate,
                gameActions,
                gameMetadataService,
                gameEventPublisher,
                List.of());
    }

    @AfterEach
    void tearDown() throws Exception {
        mocks.close();
    }

    @ParameterizedTest
    @MethodSource
    void unusableNumbersOrSets_areNotAccepted(SportType sport, SideScoreRequest first, SideScoreRequest second) {
        List<SideScoreEntry> sides = List.of(new SideScoreEntry(FIRST, first), new SideScoreEntry(SECOND, second));

        assertThatThrownBy(() -> service.saveLogged(sport, ParticipationType.TEAM, sides))
                .isInstanceOf(InputNotAcceptedException.class);
        assertNothingIsWritten();
    }

    static Stream<Arguments> unusableNumbersOrSets_areNotAccepted() {
        return Stream.of(
                Arguments.of(SportType.BASKETBALL, new Points(-1), new Points(0)),
                Arguments.of(SportType.BASKETBALL, new Points(0), new Points(1000)),
                Arguments.of(SportType.VOLLEYBALL, sets(), sets()),
                Arguments.of(SportType.VOLLEYBALL, sets(25, 25), sets(20)),
                Arguments.of(SportType.VOLLEYBALL, sets(new int[26]), sets(new int[26])),
                Arguments.of(SportType.VOLLEYBALL, sets(25), sets(-1)),
                Arguments.of(SportType.VOLLEYBALL, sets(1000), sets(25)),
                Arguments.of(SportType.TENNIS, new Tennis(List.of()), new Tennis(List.of())),
                Arguments.of(SportType.TENNIS, tennis(6, null), new Tennis(List.of())),
                Arguments.of(
                        SportType.TENNIS,
                        new Tennis(Collections.nCopies(26, new TennisSet(6, null))),
                        new Tennis(Collections.nCopies(26, new TennisSet(4, null)))),
                Arguments.of(SportType.TENNIS, tennis(-1, null), tennis(6, null)),
                Arguments.of(SportType.TENNIS, tennis(6, null), tennis(100, null)),
                Arguments.of(SportType.TENNIS, tennis(7, -1), tennis(6, null)),
                Arguments.of(SportType.TENNIS, tennis(7, null), tennis(6, 100)));
    }

    @ParameterizedTest
    @MethodSource
    void wrongKindOrTheSameSideTwice_isAnInvalidRequest(
            SportType sport, Long secondId, SideScoreRequest first, SideScoreRequest second) {
        List<SideScoreEntry> sides = List.of(new SideScoreEntry(FIRST, first), new SideScoreEntry(secondId, second));

        assertThatThrownBy(() -> service.saveLogged(sport, ParticipationType.TEAM, sides))
                .isInstanceOf(InvalidRequestException.class);
        assertNothingIsWritten();
    }

    static Stream<Arguments> wrongKindOrTheSameSideTwice_isAnInvalidRequest() {
        return Stream.of(
                Arguments.of(SportType.BASKETBALL, SECOND, sets(25), sets(20)),
                Arguments.of(SportType.BASKETBALL, SECOND, new Points(3), sets(20)),
                Arguments.of(SportType.PICKLEBALL, SECOND, tennis(6, null), tennis(4, null)),
                Arguments.of(SportType.TENNIS, SECOND, new Points(6), new Points(4)),
                Arguments.of(SportType.BASKETBALL, FIRST, new Points(3), new Points(2)));
    }

    @Test
    void threeSides_areAnInvalidRequest() {
        List<SideScoreEntry> sides = List.of(
                new SideScoreEntry(FIRST, new Points(3)),
                new SideScoreEntry(SECOND, new Points(2)),
                new SideScoreEntry(3L, new Points(1)));

        assertThatThrownBy(() -> service.saveLogged(SportType.BASKETBALL, ParticipationType.TEAM, sides))
                .isInstanceOf(InvalidRequestException.class);
        assertNothingIsWritten();
    }

    @ParameterizedTest
    @CsvSource({"BASKETBALL, -1", "BASKETBALL, 1000", "VOLLEYBALL, 26", "TENNIS, 26"})
    void unusableTotals_areNotAccepted(SportType sport, int total) {
        Game game = new Game();
        game.setSportType(sport);

        assertThatThrownBy(() -> service.saveTotals(game, Map.of(FIRST, 1, SECOND, total)))
                .isInstanceOf(InputNotAcceptedException.class);
        assertNothingIsWritten();
    }

    private void assertNothingIsWritten() {
        verifyNoInteractions(pointsScoreRepository, setsScoreRepository, tennisScoreRepository);
    }

    private static Sets sets(int... points) {
        return new Sets(Arrays.stream(points).mapToObj(SetPoints::new).toList());
    }

    private static Tennis tennis(int games, Integer tiebreakPoints) {
        return new Tennis(List.of(new TennisSet(games, tiebreakPoints)));
    }
}
