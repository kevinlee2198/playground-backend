package com.wilton.playground.league.shared.controller.converter;

import com.wilton.playground.core.controller.dto.GameMetadataResponseFactory;
import com.wilton.playground.league.shared.service.dto.GameDefaults;

/**
 * Renders stored {@link GameDefaults} as the reused {@code GameMetadata} union (for
 * {@code League.gameDefaults} and {@code GameSeries.gameDefaults}) by dispatching through
 * {@link GameMetadataResponseFactory}, whose per-sport DTOs the union's type resolver recognises.
 */
public final class GameDefaultsToGameMetadataResponse {

    private GameDefaultsToGameMetadataResponse() {}

    public static Object toResponse(GameMetadataResponseFactory factory, GameDefaults defaults) {
        return switch (defaults) {
            case GameDefaults.Basketball b -> factory.basketballMetadata(b.format(), b.periods());
            case GameDefaults.Football f -> factory.footballMetadata(f.format(), f.periods());
            case GameDefaults.Baseball b -> factory.baseballMetadata(b.innings());
            case GameDefaults.Tennis t -> factory.tennisMetadata(t.format(), t.bestOf(), t.tiebreakFinalSet());
            case GameDefaults.Volleyball v ->
                factory.volleyballMetadata(
                        v.format(), v.bestOf(), v.pointsPerSet(), v.pointsPerFinalSet(), v.winByTwo());
            case GameDefaults.Pickleball p ->
                factory.pickleballMetadata(p.format(), p.bestOf(), p.pointsPerGame(), p.winByTwo(), p.scoringType());
        };
    }
}
