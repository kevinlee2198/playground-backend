package com.wilton.playground.core.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import java.util.Map;
import java.util.Set;

public interface GameActions {

    Map<GameQuestion, Boolean> can(Set<GameQuestion> questions, PlaygroundPrincipal principal);
}
