package com.wilton.playground.league.casual.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.casual.service.dto.GameSeriesQuestion;
import java.util.Map;
import java.util.Set;

public interface GameSeriesActions {

    Map<GameSeriesQuestion, Boolean> can(Set<GameSeriesQuestion> questions, PlaygroundPrincipal principal);
}
