package com.wilton.playground.league.competition.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.competition.domain.Division;
import com.wilton.playground.league.competition.service.dto.CreateDivisionRequest;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

public interface DivisionService {

    Division createDivision(CreateDivisionRequest request, PlaygroundPrincipal principal);

    Division renameDivision(Long divisionId, String name, PlaygroundPrincipal principal);

    void deleteDivision(Long divisionId, PlaygroundPrincipal principal);

    Map<DivisionQuestion, Boolean> can(Set<DivisionQuestion> questions, PlaygroundPrincipal principal);

    Map<Long, List<Division>> findBySeasonIds(Collection<Long> seasonIds);

    List<Division> findAllByIds(Collection<Long> ids);
}
