package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.common.exception.DuplicateException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.exception.SizeException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.league.competition.domain.Division;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.repository.DivisionRepository;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRepository;
import com.wilton.playground.league.competition.repository.SeasonRepository;
import com.wilton.playground.league.competition.service.DivisionQuestion;
import com.wilton.playground.league.competition.service.DivisionService;
import com.wilton.playground.league.competition.service.dto.CreateDivisionRequest;
import com.wilton.playground.league.exception.SeasonNotFoundException;
import com.wilton.playground.league.shared.domain.CommunityKind;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.service.Communities;
import com.wilton.playground.league.shared.service.CommunityNames;
import java.util.Collection;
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

    private static final int MAX_DIVISIONS_IN_A_SEASON = 20;

    private final DivisionRepository divisionRepository;
    private final LeagueTeamRepository teamRepository;
    private final SeasonRepository seasonRepository;
    private final LeagueRepository leagueRepository;
    private final Communities communities;
    private final LeaguePermissionContext permissionContext;

    @Autowired
    DivisionServiceImpl(
            DivisionRepository divisionRepository,
            LeagueTeamRepository teamRepository,
            SeasonRepository seasonRepository,
            LeagueRepository leagueRepository,
            Communities communities,
            LeaguePermissionContext permissionContext) {
        this.divisionRepository = divisionRepository;
        this.teamRepository = teamRepository;
        this.seasonRepository = seasonRepository;
        this.leagueRepository = leagueRepository;
        this.communities = communities;
        this.permissionContext = permissionContext;
    }

    @Override
    @Transactional
    public Division createDivision(CreateDivisionRequest request, PlaygroundPrincipal principal) {
        Long seasonId = request.seasonId();
        League league = lockedLeague(
                seasonRepository.findLeagueIdById(seasonId).orElseThrow(() -> new SeasonNotFoundException(seasonId)));
        if (!seasonRepository.existsById(seasonId)) {
            throw new SeasonNotFoundException(seasonId);
        }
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
        if (divisionRepository.countBySeasonId(seasonId) >= MAX_DIVISIONS_IN_A_SEASON) {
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
        Map<Long, PermissionResource> seasons = principal == null
                ? Map.of()
                : seasonsOfTheDeletable(
                        questions.stream().map(DivisionQuestion::divisionId).collect(Collectors.toSet()));
        Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> answers = permissionContext.isAllowedMany(
                principal,
                seasons.values().stream()
                        .distinct()
                        .map(season -> new PermissionActionsOnResource(season, PlaygroundResourceAction.UPDATE))
                        .toList());
        return questions.stream().collect(Collectors.toMap(Function.identity(), question -> switch (question.action()) {
            case DELETE -> {
                PermissionResource season = seasons.get(question.divisionId());
                yield season != null
                        && answers.getOrDefault(season, Map.of()).getOrDefault(PlaygroundResourceAction.UPDATE, false);
            }
        }));
    }

    private Map<Long, PermissionResource> seasonsOfTheDeletable(Set<Long> divisionIds) {
        List<Division> divisions = divisionRepository.findAllById(divisionIds);
        Set<Long> withATeam = teamRepository.findDivisionIdsWithAnActiveTeam(divisionIds);
        List<Season> seasons = seasonRepository.findAllById(
                divisions.stream().map(Division::getSeasonId).collect(Collectors.toSet()));
        Map<Long, League> openLeagues =
                leagueRepository
                        .findAllById(seasons.stream().map(Season::getLeagueId).collect(Collectors.toSet()))
                        .stream()
                        .filter(league -> !league.isArchived())
                        .collect(Collectors.toMap(League::getId, Function.identity()));
        Map<Long, PermissionResource> openSeasons = seasons.stream()
                .filter(season -> openLeagues.containsKey(season.getLeagueId()))
                .collect(Collectors.toMap(
                        Season::getId,
                        season -> LeaguePermissionContext.seasonResource(
                                season.getId(), openLeagues.get(season.getLeagueId()))));
        return divisions.stream()
                .filter(division ->
                        openSeasons.containsKey(division.getSeasonId()) && !withATeam.contains(division.getId()))
                .collect(Collectors.toMap(Division::getId, division -> openSeasons.get(division.getSeasonId())));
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
        League league =
                lockedLeague(divisionRepository.findLeagueIdById(divisionId).orElseThrow(() -> notFound(divisionId)));
        Division division = divisionRepository.findById(divisionId).orElseThrow(() -> notFound(divisionId));
        requireOrganizer(principal, division.getSeasonId(), league);
        Communities.requireNotArchived(league);
        return division;
    }

    private League lockedLeague(Long leagueId) {
        return (League) communities.lock(CommunityKind.LEAGUE, leagueId);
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
