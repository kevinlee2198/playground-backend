package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.repository.DivisionRepository;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRepository;
import com.wilton.playground.league.competition.service.ScheduleDraftService;
import com.wilton.playground.league.competition.service.dto.ScheduleDraftGame;
import com.wilton.playground.league.competition.service.dto.ScheduleDraftRequest;
import com.wilton.playground.league.competition.service.impl.EveningSlots.Slot;
import com.wilton.playground.league.competition.service.impl.RoundRobin.Pair;
import com.wilton.playground.league.exception.LeagueNotFoundException;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class ScheduleDraftServiceImpl implements ScheduleDraftService {

    private static final int MIN_TEAMS = 2;
    private static final int MAX_TEAMS = 40;

    private final LeagueRepository leagueRepository;
    private final DivisionRepository divisionRepository;
    private final LeagueTeamRepository teamRepository;
    private final LeaguePermissionContext permissionContext;

    @Autowired
    ScheduleDraftServiceImpl(
            LeagueRepository leagueRepository,
            DivisionRepository divisionRepository,
            LeagueTeamRepository teamRepository,
            LeaguePermissionContext permissionContext) {
        this.leagueRepository = leagueRepository;
        this.divisionRepository = divisionRepository;
        this.teamRepository = teamRepository;
        this.permissionContext = permissionContext;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<List<ScheduleDraftGame>> findDraft(ScheduleDraftRequest request, PlaygroundPrincipal principal) {
        League league = leagueRepository
                .findById(request.leagueId())
                .orElseThrow(() -> new LeagueNotFoundException(request.leagueId()));
        if (league.isArchived()
                || !permissionContext.isAllowed(
                        principal,
                        LeaguePermissionContext.seasonResource(request.seasonId(), league),
                        PlaygroundResourceAction.UPDATE)) {
            return Optional.empty();
        }
        if (request.divisionId() != null
                && !divisionRepository.existsByIdAndSeasonId(request.divisionId(), request.seasonId())) {
            return Optional.empty();
        }
        return Optional.of(draft(request));
    }

    private List<ScheduleDraftGame> draft(ScheduleDraftRequest request) {
        Map<Long, LeagueTeam> teams = teamRepository.findBySeasonIdAndArchivedAtIsNull(request.seasonId()).stream()
                .filter(team ->
                        request.divisionId() == null || request.divisionId().equals(team.getDivisionId()))
                .collect(Collectors.toMap(LeagueTeam::getId, Function.identity()));
        if (teams.size() < MIN_TEAMS || teams.size() > MAX_TEAMS) {
            return List.of();
        }

        List<LocalDate> dates = playingDates(request);
        List<List<Pair>> pairsByEvening = RoundRobin.pairsByEvening(mixed(teams.keySet(), request), request.weeks());
        List<List<Slot>> slotsByEvening = EveningSlots.slotOfEachGame(pairsByEvening, slots(request));
        List<ScheduleDraftGame> games = new ArrayList<>();
        for (int evening = 0; evening < slotsByEvening.size(); evening++) {
            List<Pair> pairs = pairsByEvening.get(evening);
            List<Slot> slots = slotsByEvening.get(evening);
            for (int i = 0; i < pairs.size(); i++) {
                Pair pair = pairs.get(i);
                Slot slot = slots.get(i);
                games.add(new ScheduleDraftGame(
                        teams.get(pair.homeTeamId()),
                        teams.get(pair.awayTeamId()),
                        dates.get(evening).atTime(slot.startTime()),
                        slot.court()));
            }
        }
        games.sort(Comparator.comparing(ScheduleDraftGame::localStart)
                .thenComparingInt(game -> request.courts().indexOf(game.court())));
        return games;
    }

    private static List<Long> mixed(Set<Long> teamIds, ScheduleDraftRequest request) {
        List<Long> mixed = new ArrayList<>(teamIds);
        Collections.sort(mixed);
        Collections.shuffle(mixed, new Random(Objects.hash(request.seasonId(), request.divisionId())));
        return mixed;
    }

    private static List<LocalDate> playingDates(ScheduleDraftRequest request) {
        return Stream.iterate(request.firstDate(), date -> date.plusWeeks(1))
                .filter(date -> !request.skipDates().contains(date))
                .limit(request.weeks())
                .toList();
    }

    private static List<Slot> slots(ScheduleDraftRequest request) {
        List<String> courts = request.courts().isEmpty() ? Collections.singletonList(null) : request.courts();
        return request.startTimes().stream()
                .sorted()
                .flatMap(startTime -> courts.stream().map(court -> new Slot(startTime, court)))
                .distinct()
                .toList();
    }
}
