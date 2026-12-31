package com.wilton.playground.league.casual.service.impl;

import com.wilton.playground.common.exception.InvalidRequestException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.service.GameDepartures;
import com.wilton.playground.core.service.SeriesGameCommands;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.domain.SeriesRegular;
import com.wilton.playground.league.casual.domain.SeriesRegularId;
import com.wilton.playground.league.casual.repository.GameSeriesRepository;
import com.wilton.playground.league.casual.repository.SeriesRegularRepository;
import com.wilton.playground.league.casual.service.SeriesRegulars;
import com.wilton.playground.league.exception.GameSeriesEndedException;
import com.wilton.playground.league.exception.GameSeriesNotFoundException;
import com.wilton.playground.league.shared.domain.Membership;
import com.wilton.playground.league.shared.repository.MembershipRepository;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.user.domain.Person;
import com.wilton.playground.user.service.PersonService;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
class SeriesRegularsImpl implements SeriesRegulars {

    private final SeriesRegularRepository seriesRegularRepository;
    private final GameSeriesRepository gameSeriesRepository;
    private final MembershipRepository membershipRepository;
    private final PersonService personService;
    private final LeaguePermissionContext permissionContext;
    private final SeriesAccess seriesAccess;
    private final SeriesTimeZones seriesTimeZones;
    private final SeriesGameCommands seriesGameCommands;
    private final GameDepartures gameDepartures;
    private final TransactionTemplate transaction;

    @Autowired
    SeriesRegularsImpl(
            SeriesRegularRepository seriesRegularRepository,
            GameSeriesRepository gameSeriesRepository,
            MembershipRepository membershipRepository,
            PersonService personService,
            LeaguePermissionContext permissionContext,
            SeriesAccess seriesAccess,
            SeriesTimeZones seriesTimeZones,
            SeriesGameCommands seriesGameCommands,
            GameDepartures gameDepartures,
            PlatformTransactionManager transactionManager) {
        this.seriesRegularRepository = seriesRegularRepository;
        this.gameSeriesRepository = gameSeriesRepository;
        this.membershipRepository = membershipRepository;
        this.personService = personService;
        this.permissionContext = permissionContext;
        this.seriesAccess = seriesAccess;
        this.seriesTimeZones = seriesTimeZones;
        this.seriesGameCommands = seriesGameCommands;
        this.gameDepartures = gameDepartures;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    @Override
    @Transactional
    public GameSeries setAlwaysIn(Long seriesId, boolean alwaysIn, Long memberId, PlaygroundPrincipal principal) {
        GameSeries series = seriesAccess.lockInActiveGroup(
                seriesId,
                memberId == null ? PlaygroundResourceAction.ALWAYS_IN : PlaygroundResourceAction.UPDATE,
                principal);
        Long userId = memberId == null ? requireStillMember(series, principal) : accountOf(memberId, series);
        if (alwaysIn && !principal.id().equals(userId)) {
            throw new InvalidRequestException();
        }
        Person person = personService.getOwnPersons(List.of(userId)).getFirst();
        SeriesRegularId id = new SeriesRegularId(seriesId, person.getId());
        boolean isAlwaysIn = seriesRegularRepository.existsById(id);
        if (alwaysIn && !isAlwaysIn) {
            Instant now = Instant.now();
            if (seriesTimeZones.hasEnded(series, now)) {
                throw new GameSeriesEndedException(seriesId);
            }
            seriesRegularRepository.save(new SeriesRegular(seriesId, person, now));
            seriesGameCommands.putRegularIn(seriesId, person);
        } else if (!alwaysIn && isAlwaysIn) {
            seriesRegularRepository.deleteById(id);
        }
        return series;
    }

    private Long requireStillMember(GameSeries series, PlaygroundPrincipal principal) {
        if (!membershipRepository.existsByCommunityIdAndPerson_UserIdAndEndedAtIsNull(
                series.getGroupId(), principal.id())) {
            throw new GameSeriesNotFoundException(series.getId());
        }
        return principal.id();
    }

    private Long accountOf(Long memberId, GameSeries series) {
        Membership member = membershipRepository
                .findByIdAndEndedAtIsNull(memberId)
                .filter(found -> found.getCommunityId().equals(series.getGroupId()))
                .orElseThrow(() -> new ResourceNotFoundException("Member", "id", memberId));
        if (member.getUserId() == null) {
            throw new InvalidRequestException();
        }
        return member.getUserId();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void leaveGroup(Long groupId, Long userId) {
        seriesRegularRepository.deleteFromGroup(groupId, userId);
        gameDepartures.leaveGamesOfGroup(groupId, userId);
    }

    @Override
    @Transactional(propagation = Propagation.NEVER)
    public void closeAccount(Long userId) {
        for (Long seriesId : seriesRegularRepository.findSeriesIdsOfRegular(userId)) {
            transaction.executeWithoutResult(_ -> {
                gameSeriesRepository.findByIdForUpdate(seriesId);
                seriesRegularRepository.deleteFromSeries(seriesId, userId);
            });
        }
        transaction.executeWithoutResult(_ -> gameDepartures.leaveAllGames(userId));
    }

    @Override
    @Transactional(readOnly = true)
    public Set<Long> findSeriesIdsOfRegular(Collection<Long> seriesIds, PlaygroundPrincipal principal) {
        return principal == null ? Set.of() : seriesRegularRepository.findSeriesIdsOfRegular(seriesIds, principal.id());
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, List<Membership>> findRegulars(Collection<Long> seriesIds, PlaygroundPrincipal principal) {
        Map<Long, Long> groupIdBySeriesId = gameSeriesRepository.findAllById(seriesIds).stream()
                .collect(Collectors.toMap(GameSeries::getId, GameSeries::getGroupId));
        Set<Long> administered = groupIdBySeriesId.values().stream()
                .distinct()
                .filter(groupId -> permissionContext.isAllowed(
                        principal, GameSeriesServiceImpl.resource(groupId, null), PlaygroundResourceAction.UPDATE))
                .collect(Collectors.toSet());
        groupIdBySeriesId.values().retainAll(administered);
        if (groupIdBySeriesId.isEmpty()) {
            return Map.of();
        }
        List<SeriesRegular> regulars = seriesRegularRepository.findInOrder(groupIdBySeriesId.keySet());
        Map<GroupAccount, Membership> members = new HashMap<>();
        for (Membership member : membershipRepository.findByCommunityIdInAndPerson_UserIdInAndEndedAtIsNull(
                administered,
                regulars.stream()
                        .map(regular -> regular.getPerson().getUserId())
                        .collect(Collectors.toSet()))) {
            members.put(new GroupAccount(member.getCommunityId(), member.getUserId()), member);
        }
        Map<Long, List<Membership>> result = new HashMap<>();
        for (SeriesRegular regular : regulars) {
            Long seriesId = regular.getId().seriesId();
            Membership member = members.get(new GroupAccount(
                    groupIdBySeriesId.get(seriesId), regular.getPerson().getUserId()));
            if (member != null) {
                result.computeIfAbsent(seriesId, _ -> new ArrayList<>()).add(member);
            }
        }
        return result;
    }

    private record GroupAccount(Long groupId, Long userId) {}
}
