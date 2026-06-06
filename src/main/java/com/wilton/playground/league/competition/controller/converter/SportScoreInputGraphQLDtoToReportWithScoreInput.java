package com.wilton.playground.league.competition.controller.converter;

import com.wilton.playground.league.competition.controller.dto.SportScoreInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.TeamScoreEntryInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.TeamScoresInputGraphQLDto;
import com.wilton.playground.league.competition.service.dto.ReportWithScoreInput;
import com.wilton.playground.league.exception.ScoreErrorCode;
import com.wilton.playground.league.exception.ScoreValidationException;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

/**
 * Translates the GraphQL {@code @oneOf SportScoreInput} into a sealed-interface
 * {@link ReportWithScoreInput}. The {@code @oneOf} constraint is enforced by graphql-java itself
 * (rejecting payloads with zero or multiple non-null branches), so the converter just needs to
 * pick the single set branch and re-package the {@code teamScores} list.
 */
public class SportScoreInputGraphQLDtoToReportWithScoreInput
        implements Converter<SportScoreInputGraphQLDto, ReportWithScoreInput> {

    @Override
    public @Nullable ReportWithScoreInput convert(SportScoreInputGraphQLDto source) {
        if (source.basketball() != null) {
            return new ReportWithScoreInput.Basketball(toTeamScores(source.basketball()));
        }
        if (source.football() != null) {
            return new ReportWithScoreInput.Football(toTeamScores(source.football()));
        }
        if (source.baseball() != null) {
            return new ReportWithScoreInput.Baseball(toTeamScores(source.baseball()));
        }
        if (source.tennis() != null) {
            return new ReportWithScoreInput.Tennis(toTeamScores(source.tennis()));
        }
        if (source.volleyball() != null) {
            return new ReportWithScoreInput.Volleyball(toTeamScores(source.volleyball()));
        }
        if (source.pickleball() != null) {
            return new ReportWithScoreInput.Pickleball(toTeamScores(source.pickleball()));
        }
        // Defensive: graphql-java enforces @oneOf, so this branch should be unreachable. Surfacing
        // it as a typed validation failure is preferable to NPE-ing downstream.
        throw new ScoreValidationException(
                ScoreErrorCode.SPORT_MISMATCH, "No sport branch set on SportScoreInput @oneOf payload");
    }

    private static List<ReportWithScoreInput.TeamScore> toTeamScores(TeamScoresInputGraphQLDto source) {
        if (source.teamScores() == null) {
            return List.of();
        }
        return source.teamScores().stream()
                .map(SportScoreInputGraphQLDtoToReportWithScoreInput::toTeamScore)
                .toList();
    }

    private static ReportWithScoreInput.TeamScore toTeamScore(TeamScoreEntryInputGraphQLDto entry) {
        // value is GraphQL Int! (non-null), but the GraphQL coercion produces an Integer; unbox
        // here since the service-layer record holds primitive int.
        return new ReportWithScoreInput.TeamScore(entry.teamInstanceId(), entry.value());
    }
}
