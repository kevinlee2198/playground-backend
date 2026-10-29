package com.wilton.playground.core.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.service.dto.GameCapabilities;
import java.util.Collection;
import java.util.Map;

public interface GameCapabilityService {

    /**
     * Computes what the viewer may do to each game, with a single Cerbos batch call.
     *
     * @param gameIds   the games to evaluate; unknown ids are omitted from the result
     * @param principal the viewer; {@code null} for an anonymous viewer, who gets
     *                  {@link GameCapabilities#none} for every game without a Cerbos call
     * @return capabilities keyed by game id
     */
    Map<Long, GameCapabilities> capabilitiesFor(Collection<Long> gameIds, PlaygroundPrincipal principal);
}
