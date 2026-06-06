package com.wilton.playground.league.competition.controller.converter;

import com.wilton.playground.league.competition.controller.dto.LeagueGameDefaultsInputGraphQLDto;
import com.wilton.playground.league.competition.service.dto.LeagueGameDefaults;
import org.jspecify.annotations.Nullable;

/**
 * Translates the reused {@code GameMetadataInput @oneOf} (bound to
 * {@link LeagueGameDefaultsInputGraphQLDto}) into the sealed {@link LeagueGameDefaults}. The
 * {@code @oneOf} constraint is enforced by graphql-java, so the translator just picks the single set
 * branch. Invoked as the nested field of {@code CreateLeagueInput}, so it is a static helper called
 * by {@link CreateLeagueInputGraphQLDtoToCreateLeagueRequest} rather than a registered
 * {@code Converter}.
 */
public final class LeagueGameDefaultsInputGraphQLDtoToLeagueGameDefaults {

    private LeagueGameDefaultsInputGraphQLDtoToLeagueGameDefaults() {}

    public static @Nullable LeagueGameDefaults toLeagueGameDefaults(
            @Nullable LeagueGameDefaultsInputGraphQLDto source) {
        if (source == null) {
            return null;
        }
        if (source.basketball() != null) {
            LeagueGameDefaultsInputGraphQLDto.Basketball b = source.basketball();
            return new LeagueGameDefaults.Basketball(b.format(), b.periods());
        }
        if (source.football() != null) {
            LeagueGameDefaultsInputGraphQLDto.Football f = source.football();
            return new LeagueGameDefaults.Football(f.format(), f.periods());
        }
        if (source.baseball() != null) {
            return new LeagueGameDefaults.Baseball(source.baseball().innings());
        }
        if (source.tennis() != null) {
            LeagueGameDefaultsInputGraphQLDto.Tennis t = source.tennis();
            return new LeagueGameDefaults.Tennis(t.format(), t.bestOf(), t.tiebreakFinalSet());
        }
        if (source.volleyball() != null) {
            LeagueGameDefaultsInputGraphQLDto.Volleyball v = source.volleyball();
            return new LeagueGameDefaults.Volleyball(
                    v.format(), v.bestOf(), v.pointsPerSet(), v.pointsPerFinalSet(), v.winByTwo());
        }
        if (source.pickleball() != null) {
            LeagueGameDefaultsInputGraphQLDto.Pickleball p = source.pickleball();
            return new LeagueGameDefaults.Pickleball(
                    p.format(), p.bestOf(), p.pointsPerGame(), p.winByTwo(), p.scoringType());
        }
        // Defensive: graphql-java enforces @oneOf (exactly one branch), so this is unreachable for
        // a non-null payload. A non-null wrapper with no branch set would be a binding bug.
        throw new IllegalStateException("No sport branch set on gameDefaults @oneOf payload");
    }
}
