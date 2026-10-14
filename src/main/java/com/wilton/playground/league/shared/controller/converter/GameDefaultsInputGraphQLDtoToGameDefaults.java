package com.wilton.playground.league.shared.controller.converter;

import com.wilton.playground.league.shared.controller.dto.GameDefaultsInputGraphQLDto;
import com.wilton.playground.league.shared.service.dto.GameDefaults;
import org.jspecify.annotations.Nullable;

/**
 * Translates the reused {@code GameMetadataInput @oneOf} (bound to
 * {@link GameDefaultsInputGraphQLDto}) into the sealed {@link GameDefaults}. The {@code @oneOf}
 * constraint is enforced by graphql-java, so the translator just picks the single set branch.
 * Invoked as a nested field of the parent create inputs ({@code CreateLeagueInput},
 * {@code CreateGameSeriesInput}), so it is a static helper called by the parent input converters
 * rather than a registered {@code Converter}.
 */
public final class GameDefaultsInputGraphQLDtoToGameDefaults {

    private GameDefaultsInputGraphQLDtoToGameDefaults() {}

    public static @Nullable GameDefaults toGameDefaults(@Nullable GameDefaultsInputGraphQLDto source) {
        if (source == null) {
            return null;
        }
        if (source.basketball() != null) {
            GameDefaultsInputGraphQLDto.Basketball b = source.basketball();
            return new GameDefaults.Basketball(b.format(), b.periods());
        }
        if (source.football() != null) {
            GameDefaultsInputGraphQLDto.Football f = source.football();
            return new GameDefaults.Football(f.format(), f.periods());
        }
        if (source.baseball() != null) {
            return new GameDefaults.Baseball(source.baseball().innings());
        }
        if (source.tennis() != null) {
            GameDefaultsInputGraphQLDto.Tennis t = source.tennis();
            return new GameDefaults.Tennis(t.format(), t.bestOf(), t.tiebreakFinalSet());
        }
        if (source.volleyball() != null) {
            GameDefaultsInputGraphQLDto.Volleyball v = source.volleyball();
            return new GameDefaults.Volleyball(
                    v.format(), v.bestOf(), v.pointsPerSet(), v.pointsPerFinalSet(), v.winByTwo());
        }
        if (source.pickleball() != null) {
            GameDefaultsInputGraphQLDto.Pickleball p = source.pickleball();
            return new GameDefaults.Pickleball(
                    p.format(), p.bestOf(), p.pointsPerGame(), p.winByTwo(), p.scoringType());
        }
        // Defensive: graphql-java enforces @oneOf (exactly one branch), so this is unreachable for
        // a non-null payload. A non-null wrapper with no branch set would be a binding bug.
        throw new IllegalStateException("No sport branch set on gameDefaults @oneOf payload");
    }
}
