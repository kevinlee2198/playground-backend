package com.wilton.playground.league.competition.controller.dto;

import com.wilton.playground.common.api.HasPlaceInput;
import com.wilton.playground.common.api.geo.converter.PlaceInputs;
import com.wilton.playground.common.api.geo.dto.PlaceInputGraphQLDto;
import com.wilton.playground.core.domain.GameKind;
import com.wilton.playground.core.service.dto.LogLeagueGameRequest;
import com.wilton.playground.core.service.dto.LogLeagueGameRequest.Forfeit;
import com.wilton.playground.core.service.dto.LogLeagueGameRequest.Result;
import com.wilton.playground.core.service.dto.LogLeagueGameRequest.Score;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

public record AddPlayedLeagueGameInputGraphQLDto(
        @NotNull UUID requestId,
        Long seasonId,
        Long homeTeamId,
        Long awayTeamId,
        LocalDate date,
        LocalDateTime localStart,
        @Valid PlaceInputGraphQLDto place,
        @Size(max = 50) String court,
        PlayedLeagueResultInputGraphQLDto result,
        GameKind kind)
        implements HasPlaceInput {

    public record PlayedLeagueResultInputGraphQLDto(
            PlayedLeagueScoreInputGraphQLDto score, PlayedLeagueForfeitInputGraphQLDto forfeit) {

        private Result toResult() {
            return score == null ? new Forfeit(forfeit.winnerTeamId()) : new Score(score.home(), score.away());
        }
    }

    public record PlayedLeagueScoreInputGraphQLDto(int home, int away) {}

    public record PlayedLeagueForfeitInputGraphQLDto(Long winnerTeamId) {}

    public LogLeagueGameRequest toRequest() {
        return new LogLeagueGameRequest(
                requestId,
                seasonId,
                homeTeamId,
                awayTeamId,
                date,
                localStart,
                PlaceInputs.toPlace(this),
                kind,
                result.toResult());
    }
}
