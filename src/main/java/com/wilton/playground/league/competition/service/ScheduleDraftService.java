package com.wilton.playground.league.competition.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.competition.service.dto.ScheduleDraftGame;
import com.wilton.playground.league.competition.service.dto.ScheduleDraftRequest;
import java.util.List;
import java.util.Optional;

public interface ScheduleDraftService {

    Optional<List<ScheduleDraftGame>> findDraft(ScheduleDraftRequest request, PlaygroundPrincipal principal);
}
