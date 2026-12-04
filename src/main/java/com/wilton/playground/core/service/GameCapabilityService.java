package com.wilton.playground.core.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.service.dto.GameCapabilities;
import java.util.Collection;
import java.util.Map;

public interface GameCapabilityService {

    Map<Long, GameCapabilities> capabilitiesFor(Collection<Long> gameIds, PlaygroundPrincipal principal);
}
