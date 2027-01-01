package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.common.exception.DuplicateException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.exception.SizeException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.league.competition.domain.Division;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.repository.DivisionRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRepository;
import com.wilton.playground.league.competition.service.DivisionAction;
import com.wilton.playground.league.competition.service.DivisionQuestion;
import com.wilton.playground.league.competition.service.DivisionService;
import com.wilton.playground.league.competition.service.dto.CreateDivisionRequest;
import com.wilton.playground.league.competition.service.impl.LeagueSeasons.SeasonInLeague;
import com.wilton.playground.league.competition.service.impl.SeasonSchedules.SeasonSchedule;
import com.wilton.playground.league.shared.domain.CommunityKind;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.service.Communities;
import com.wilton.playground.league.shared.service.CommunityNames;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DivisionServiceImpl implements DivisionService {

    private final DivisionRepository divisionRepository;
    private final LeagueTeamRepository teamRepository;
    private final LeagueSeasons leagueSeasons;
    private final SeasonSchedules seasonSchedules;
    private final Communities communities;
    private final LeaguePermissionContext permissionContext;

    @Autowired
    DivisionServiceImpl(
            DivisionRepository divisionRepository,
            LeagueTeamRepository teamRepository,
            LeagueSeasons leagueSeasons,
            SeasonSchedules seasonSchedules,
            Communities communities,
            LeaguePermissionContext permissionContext) {
        this.divisionRepository = divisionRepository;
        this.teamRepository = teamRepository;
        this.leagueSeasons = leagueSeasons;
        this.seasonSchedules = seasonSchedules;
        this.communities = communities;
        this.permissionContext = permissionContext;
    }

    @Override
    @Transactional
    public Division createDivision(CreateDivisionRequest request, PlaygroundPrincipal principal) {
        Long seasonId = request.seasonId();
        League league = leagueSeasons.lockSeason(seasonId).league();
        requireOrganizer(principal, seasonId, league);

        Optional<Division> created = divisionRepository.findBySeasonIdAndRequestId(seasonId, request.requestId());
        if (created.isPresent()) {
            return created.get();
        }

        Communities.requireNotArchived(league);
        String name = accepted(request.name());
        if (divisionRepository.findByNameInAnyCase(seasonId, name).isPresent()) {
            throw new DuplicateException();
        }
        if (divisionRepository.countBySeasonId(seasonId) >= SeasonDivisions.MAX_IN_A_SEASON) {
            throw new SizeException();
        }

        Division division = new Division();
        division.setSeasonId(seasonId);
        division.setName(name);
        division.setRequestId(request.requestId());
        return divisionRepository.save(division);
    }

    @Override
    @Transactional
    public Division renameDivision(Long divisionId, String name, PlaygroundPrincipal principal) {
        Division division = lockedForChange(divisionId, principal);
        String newName = accepted(name);
        if (divisionRepository
                .findByNameInAnyCase(division.getSeasonId(), newName)
                .filter(found -> !found.getId().equals(divisionId))
                .isPresent()) {
            throw new DuplicateException();
        }
        division.setName(newName);
        return divisionRepository.save(division);
    }

    @Override
    @Transactional
    public void deleteDivision(Long divisionId, PlaygroundPrincipal principal) {
        Division division = lockedForChange(divisionId, principal);
        List<LeagueTeam> teams = teamRepository.findByDivisionId(divisionId);
        if (teams.stream().anyMatch(team -> team.getArchivedAt() == null)) {
            throw new WrongStateException();
        }
        teams.forEach(team -> team.setDivisionId(null));
        teamRepository.saveAll(teams);
        divisionRepository.delete(division);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<DivisionQuestion, Boolean> can(Set<DivisionQuestion> questions, PlaygroundPrincipal principal) {
        return permissionContext.answer(questions, this::requestsForThePossible, principal);
    }

    private Map<DivisionQuestion, PermissionActionsOnResource> requestsForThePossible(Set<DivisionQuestion> questions) {
        Set<Long> divisionIds =
                questions.stream().map(DivisionQuestion::divisionId).collect(Collectors.toSet());
        Map<Long, Division> divisions = divisionRepository.findAllById(divisionIds).stream()
                .collect(Collectors.toMap(Division::getId, Function.identity()));
        Set<Long> withATeam = teamRepository.findDivisionIdsWithAnActiveTeam(divisionIds);
        Set<Long> seasonIds =
                divisions.values().stream().map(Division::getSeasonId).collect(Collectors.toSet());
        Map<Long, SeasonInLeague> seasons = leagueSeasons.findSeasons(seasonIds);
        boolean askedForASchedule = questions.stream().anyMatch(question -> question.action() != DivisionAction.DELETE);
        Map<Long, SeasonSchedule> schedules = askedForASchedule ? seasonSchedules.findBySeasonIds(seasonIds) : Map.of();

        Map<DivisionQuestion, PermissionActionsOnResource> requests = new HashMap<>();
        for (DivisionQuestion question : questions) {
            Division division = divisions.get(question.divisionId());
            if (division == null) {
                continue;
            }
            League league = seasons.get(division.getSeasonId()).league();
            SeasonSchedule schedule = schedules.get(division.getSeasonId());
            boolean possibleNow = !league.isArchived()
                    && switch (question.action()) {
                        case DELETE -> !withATeam.contains(division.getId());
                        case PUBLISH_SCHEDULE -> schedule.canBePublished(league, division.getId());
                        case TAKE_BACK_SCHEDULE -> schedule.canBeTakenBack(division.getId());
                    };
            if (possibleNow) {
                requests.put(
                        question,
                        new PermissionActionsOnResource(
                                LeaguePermissionContext.seasonResource(division.getSeasonId(), league),
                                onTheSeason(question.action())));
            }
        }
        return requests;
    }

    private static PlaygroundResourceAction onTheSeason(DivisionAction action) {
        return switch (action) {
            case DELETE -> PlaygroundResourceAction.UPDATE;
            case PUBLISH_SCHEDULE -> PlaygroundResourceAction.PUBLISH_SCHEDULE;
            case TAKE_BACK_SCHEDULE -> PlaygroundResourceAction.TAKE_BACK_SCHEDULE;
        };
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, List<Division>> findBySeasonIds(Collection<Long> seasonIds) {
        return divisionRepository.findBySeasonIdInOrderByCreatedDateAscIdAsc(seasonIds).stream()
                .collect(Collectors.groupingBy(Division::getSeasonId));
    }

    @Override
    @Transactional(readOnly = true)
    public List<Division> findAllByIds(Collection<Long> ids) {
        return divisionRepository.findAllById(ids);
    }

    private Division lockedForChange(Long divisionId, PlaygroundPrincipal principal) {
        Long leagueId = divisionRepository.findLeagueIdById(divisionId).orElseThrow(() -> notFound(divisionId));
        League league = (League) communities.lock(CommunityKind.LEAGUE, leagueId);
        Division division = divisionRepository.findById(divisionId).orElseThrow(() -> notFound(divisionId));
        requireOrganizer(principal, division.getSeasonId(), league);
        Communities.requireNotArchived(league);
        return division;
    }

    private void requireOrganizer(PlaygroundPrincipal principal, Long seasonId, League league) {
        permissionContext.assertOwnerAdmin(
                principal,
                LeaguePermissionContext.seasonResource(seasonId, league),
                OwnerType.LEAGUE,
                league.getId(),
                PlaygroundResourceAction.UPDATE);
    }

    private static String accepted(String name) {
        CommunityNames.requireText(name);
        String stripped = name.strip();
        if (stripped.length() > Division.MAX_NAME_LENGTH) {
            throw new SizeException();
        }
        return stripped;
    }

    private static ResourceNotFoundException notFound(Long divisionId) {
        return new ResourceNotFoundException("Division", "id", divisionId);
    }
}
