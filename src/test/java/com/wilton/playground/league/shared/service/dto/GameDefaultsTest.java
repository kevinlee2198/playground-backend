package com.wilton.playground.league.shared.service.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.ParticipationType;
import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.core.domain.sport.PickleballFormat;
import com.wilton.playground.core.domain.sport.TennisFormat;
import com.wilton.playground.core.service.dto.sport.BaseballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.BasketballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.TennisGameMetadataRequest;
import com.wilton.playground.league.exception.GameDefaultsRequiredException;
import com.wilton.playground.league.exception.GameDefaultsSportMismatchException;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class GameDefaultsTest {

    @Nested
    class RequireMatching {

        @Test
        void null_throwsRequired() {
            assertThatThrownBy(() -> GameDefaults.requireMatching(SportType.BASKETBALL, null))
                    .isInstanceOf(GameDefaultsRequiredException.class);
        }

        @Test
        void unsupportedSport_throwsRequired_notMismatch_evenWithDefaults() {
            assertThatThrownBy(() -> GameDefaults.requireMatching(SportType.SOFTBALL, new GameDefaults.Baseball(7)))
                    .isInstanceOf(GameDefaultsRequiredException.class)
                    .hasMessageContaining("no game defaults support")
                    .satisfies(e -> assertThat(((GameDefaultsRequiredException) e).getSupportedSports())
                            .isEqualTo(GameDefaults.SUPPORTED_SPORTS));
        }

        @Test
        void wrongSport_throwsMismatch() {
            assertThatThrownBy(() -> GameDefaults.requireMatching(
                            SportType.BASKETBALL, new GameDefaults.Tennis(TennisFormat.SINGLES, 3, true)))
                    .isInstanceOf(GameDefaultsSportMismatchException.class);
        }

        @Test
        void missingFormat_throwsIllegalArgument_becauseCoreMetadataRequiresIt() {
            assertThatThrownBy(() ->
                            GameDefaults.requireMatching(SportType.TENNIS, new GameDefaults.Tennis(null, 3, true)))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("format");
        }

        @Test
        void baseballHasNoFormat_isAccepted() {
            GameDefaults.requireMatching(SportType.BASEBALL, new GameDefaults.Baseball(9));
        }
    }

    @Nested
    class ToGameMetadataRequest {

        @Test
        void basketball_mapsFields() {
            assertThat(new GameDefaults.Basketball(BasketballFormat.THREE_ON_THREE, 2).toGameMetadataRequest())
                    .isEqualTo(new BasketballGameMetadataRequest(BasketballFormat.THREE_ON_THREE, 2));
        }

        @Test
        void tennis_mapsFields() {
            assertThat(new GameDefaults.Tennis(TennisFormat.DOUBLES, 5, false).toGameMetadataRequest())
                    .isEqualTo(new TennisGameMetadataRequest(TennisFormat.DOUBLES, 5, false));
        }

        @Test
        void baseball_mapsFields() {
            assertThat(new GameDefaults.Baseball(7).toGameMetadataRequest())
                    .isEqualTo(new BaseballGameMetadataRequest(7));
        }
    }

    @Nested
    class ParticipationTypeDerivation {

        @Test
        void singlesFormats_areIndividual() {
            assertThat(new GameDefaults.Tennis(TennisFormat.SINGLES, 3, true).participationType())
                    .isEqualTo(ParticipationType.INDIVIDUAL);
            assertThat(new GameDefaults.Pickleball(PickleballFormat.SINGLES, 3, 11, true, null).participationType())
                    .isEqualTo(ParticipationType.INDIVIDUAL);
        }

        @Test
        void doublesAndTeamSports_areTeam() {
            assertThat(new GameDefaults.Tennis(TennisFormat.DOUBLES, 3, true).participationType())
                    .isEqualTo(ParticipationType.TEAM);
            assertThat(new GameDefaults.Basketball(BasketballFormat.FIVE_ON_FIVE, 4).participationType())
                    .isEqualTo(ParticipationType.TEAM);
            assertThat(new GameDefaults.Baseball(9).participationType()).isEqualTo(ParticipationType.TEAM);
        }
    }
}
