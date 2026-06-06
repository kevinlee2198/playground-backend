package com.wilton.playground.core.controller.dto;

import com.wilton.playground.core.controller.dto.sport.baseball.BaseballGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.basketball.BasketballGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.football.FootballGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.pickleball.PickleballGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.tennis.TennisGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.volleyball.VolleyballGameMetadataGraphQLDto;
import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.core.domain.sport.FootballFormat;
import com.wilton.playground.core.domain.sport.PickleballFormat;
import com.wilton.playground.core.domain.sport.PickleballScoringType;
import com.wilton.playground.core.domain.sport.TennisFormat;
import com.wilton.playground.core.domain.sport.VolleyballFormat;
import org.springframework.stereotype.Component;

/**
 * Builds the per-sport {@code *GameMetadataGraphQLDto} instances that back the {@code GameMetadata}
 * GraphQL union. Returns {@code Object} so callers in other modules (e.g. the league module's
 * {@code League.gameDefaults} resolver) can render the union without importing the per-sport DTO
 * classes, which live in package-private sport subpackages. The returned instances are dispatched
 * by the {@code GameMetadata} type resolver in {@code GraphQLConfig} via {@code instanceof}.
 */
@Component
public class GameMetadataResponseFactory {

    public Object basketballMetadata(BasketballFormat format, Integer periods) {
        return new BasketballGameMetadataGraphQLDto(format, periods);
    }

    public Object footballMetadata(FootballFormat format, Integer periods) {
        return new FootballGameMetadataGraphQLDto(format, periods);
    }

    public Object baseballMetadata(Integer innings) {
        return new BaseballGameMetadataGraphQLDto(innings);
    }

    public Object tennisMetadata(TennisFormat format, Integer bestOf, Boolean tiebreakFinalSet) {
        // Schema exposes bestOf/tiebreakFinalSet as non-null; mirror the entity→DTO converter's
        // null defaults (TennisGameMetadataToTennisGameMetadataGraphQLDto) so a league that omitted
        // them at create time still renders.
        return new TennisGameMetadataGraphQLDto(
                format, bestOf != null ? bestOf : 0, tiebreakFinalSet != null ? tiebreakFinalSet : false);
    }

    public Object volleyballMetadata(
            VolleyballFormat format,
            Integer bestOf,
            Integer pointsPerSet,
            Integer pointsPerFinalSet,
            Boolean winByTwo) {
        return new VolleyballGameMetadataGraphQLDto(format, bestOf, pointsPerSet, pointsPerFinalSet, winByTwo);
    }

    public Object pickleballMetadata(
            PickleballFormat format,
            Integer bestOf,
            Integer pointsPerGame,
            Boolean winByTwo,
            PickleballScoringType scoringType) {
        return new PickleballGameMetadataGraphQLDto(format, bestOf, pointsPerGame, winByTwo, scoringType);
    }
}
