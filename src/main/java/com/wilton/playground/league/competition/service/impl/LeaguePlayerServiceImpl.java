package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeaguePlayer;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.domain.LeagueTeamRoster;
import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.event.LeaguePlayerAddedEvent;
import com.wilton.playground.league.competition.event.LeaguePlayerRemovedEvent;
import com.wilton.playground.league.competition.event.LeaguePlayerSwappedEvent;
import com.wilton.playground.league.competition.event.LeagueTeamRosterChangedEvent;
import com.wilton.playground.league.competition.repository.LeaguePlayerRepository;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRosterRepository;
import com.wilton.playground.league.competition.repository.SeasonRepository;
import com.wilton.playground.league.competition.service.LeaguePlayerService;
import com.wilton.playground.league.competition.service.dto.CreateLeaguePlaceholderPlayerRequest;
import com.wilton.playground.league.competition.service.dto.SwapLeagueTeamPlayerResult;
import com.wilton.playground.league.competition.service.dto.UpdateLeaguePlaceholderPlayerRequest;
import com.wilton.playground.league.exception.ArchivedLeagueTeamException;
import com.wilton.playground.league.exception.CrossLeaguePlayerException;
import com.wilton.playground.league.exception.InsufficientLeagueRoleException;
import com.wilton.playground.league.exception.LeagueNotFoundException;
import com.wilton.playground.league.exception.LeaguePlayerNotFoundException;
import com.wilton.playground.league.exception.LeagueTeamNotFoundException;
import com.wilton.playground.league.exception.PlaceholderHasReferencesException;
import com.wilton.playground.league.exception.SeasonNotFoundException;
import com.wilton.playground.league.shared.api.LeaguePlayerFacade;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.domain.PlayerStatus;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.OwnerArchiveGate;
import com.wilton.playground.league.shared.security.ResourceKinds;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Window;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LeaguePlayerServiceImpl implements LeaguePlayerService, LeaguePlayerFacade {

    private static final Logger log = LoggerFactory.getLogger(LeaguePlayerServiceImpl.class);

    static final String LEAGUE_PLAYER_RESOURCE_KIND = ResourceKinds.LEAGUE_PLAYER;
    static final String LEAGUE_TEAM_RESOURCE_KIND = ResourceKinds.LEAGUE_TEAM;

    private final LeaguePlayerRepository playerRepository;
    private final LeagueTeamRepository teamRepository;
    private final LeagueTeamRosterRepository rosterRepository;
    private final SeasonRepository seasonRepository;
    private final LeagueRepository leagueRepository;
    private final LeaguePermissionContext permissionContext;
    private final ApplicationEventPublisher eventPublisher;
    private final OwnerArchiveGate ownerArchiveGate;

    @Autowired
    public LeaguePlayerServiceImpl(
            LeaguePlayerRepository playerRepository,
            LeagueTeamRepository teamRepository,
            LeagueTeamRosterRepository rosterRepository,
            SeasonRepository seasonRepository,
            LeagueRepository leagueRepository,
            LeaguePermissionContext permissionContext,
            ApplicationEventPublisher eventPublisher,
            OwnerArchiveGate ownerArchiveGate) {
        this.playerRepository = playerRepository;
        this.teamRepository = teamRepository;
        this.rosterRepository = rosterRepository;
        this.seasonRepository = seasonRepository;
        this.leagueRepository = leagueRepository;
        this.permissionContext = permissionContext;
        this.eventPublisher = eventPublisher;
        this.ownerArchiveGate = ownerArchiveGate;
    }

    @Override
    @Transactional
    public LeaguePlayer createPlaceholder(CreateLeaguePlaceholderPlayerRequest request, PlaygroundPrincipal principal) {
        League league = requireLeague(request.leagueId());
        assertLeagueAllowed(
                principal, playerResource(null, attrsFor(league)), league.getId(), PlaygroundResourceAction.CREATE);
        ownerArchiveGate.requireNotArchived(OwnerType.LEAGUE, league.getId());

        LeaguePlayer player = new LeaguePlayer();
        player.setLeagueId(league.getId());
        player.setUserId(null);
        player.setDisplayName(request.displayName());
        player.setStatus(PlayerStatus.ACTIVE);
        LeaguePlayer saved = playerRepository.save(player);
        eventPublisher.publishEvent(new LeaguePlayerAddedEvent(
                saved.getId(), league.getId(), null, saved.getDisplayName(), principal.id()));
        log.debug("Placeholder LeaguePlayer {} created in league {}", saved.getId(), league.getId());
        return saved;
    }

    @Override
    @Transactional
    public LeaguePlayer updatePlaceholder(UpdateLeaguePlaceholderPlayerRequest request, PlaygroundPrincipal principal) {
        LeaguePlayer player = requireById(request.playerId());
        League league = requireLeague(player.getLeagueId());
        assertLeagueAllowed(
                principal,
                playerResource(player.getId(), attrsFor(league)),
                league.getId(),
                PlaygroundResourceAction.UPDATE);
        ownerArchiveGate.requireNotArchived(OwnerType.LEAGUE, league.getId());

        if (player.getUserId() != null) {
            // Real-user display names come from PlaygroundUser, not the player row.
            throw new IllegalArgumentException(
                    "LeaguePlayer " + player.getId() + " is backed by a real user; updatePlaceholder is not allowed");
        }
        if (request.displayName() != null) {
            player.setDisplayName(request.displayName());
        }
        return playerRepository.save(player);
    }

    @Override
    @Transactional
    public void deletePlaceholder(Long playerId, PlaygroundPrincipal principal) {
        LeaguePlayer player = requireById(playerId);
        League league = requireLeague(player.getLeagueId());
        assertLeagueAllowed(
                principal,
                playerResource(player.getId(), attrsFor(league)),
                league.getId(),
                PlaygroundResourceAction.DELETE);
        ownerArchiveGate.requireNotArchived(OwnerType.LEAGUE, league.getId());

        if (player.getUserId() != null) {
            throw new IllegalArgumentException(
                    "LeaguePlayer " + player.getId() + " is backed by a real user; use removePlayer instead");
        }
        long refs = rosterRepository.countByPlayerIdAndRemovedAtIsNull(player.getId());
        if (refs > 0) {
            throw new PlaceholderHasReferencesException(player.getId(), refs);
        }
        playerRepository.delete(player);
    }

    @Override
    @Transactional
    public LeagueTeamRoster addPlayerToTeam(Long teamId, Long playerId, PlaygroundPrincipal principal) {
        LeagueTeam team = requireTeam(teamId);
        Season season = requireSeason(team.getSeasonId());
        League league = requireLeague(season.getLeagueId());
        assertLeagueAllowed(
                principal,
                teamResource(team.getId(), attrsFor(league)),
                league.getId(),
                PlaygroundResourceAction.UPDATE);
        ownerArchiveGate.requireNotArchived(OwnerType.LEAGUE, league.getId());
        requireTeamNotArchived(team);

        LeaguePlayer player = requireById(playerId);
        if (!player.getLeagueId().equals(league.getId())) {
            throw new CrossLeaguePlayerException(player.getId(), league.getId());
        }
        if (player.getStatus() == PlayerStatus.REMOVED) {
            throw new IllegalStateException("LeaguePlayer " + player.getId() + " is REMOVED; cannot roster");
        }
        Optional<LeagueTeamRoster> existing =
                rosterRepository.findByTeamIdAndPlayerIdAndRemovedAtIsNull(team.getId(), player.getId());
        if (existing.isPresent()) {
            return existing.get();
        }
        LeagueTeamRoster entry = new LeagueTeamRoster();
        entry.setTeamId(team.getId());
        entry.setPlayerId(player.getId());
        entry.setAddedAt(Instant.now());
        LeagueTeamRoster saved = rosterRepository.save(entry);
        eventPublisher.publishEvent(new LeagueTeamRosterChangedEvent(
                team.getId(), league.getId(), List.of(player.getId()), List.of(), principal.id()));
        return saved;
    }

    @Override
    @Transactional
    public LeagueTeamRoster removePlayerFromTeam(Long teamId, Long playerId, PlaygroundPrincipal principal) {
        LeagueTeam team = requireTeam(teamId);
        Season season = requireSeason(team.getSeasonId());
        League league = requireLeague(season.getLeagueId());
        assertLeagueAllowed(
                principal,
                teamResource(team.getId(), attrsFor(league)),
                league.getId(),
                PlaygroundResourceAction.UPDATE);
        ownerArchiveGate.requireNotArchived(OwnerType.LEAGUE, league.getId());
        requireTeamNotArchived(team);

        LeagueTeamRoster entry = rosterRepository
                .findByTeamIdAndPlayerIdAndRemovedAtIsNull(team.getId(), playerId)
                .orElseThrow(() -> new IllegalStateException(
                        "No active roster entry for team " + team.getId() + " player " + playerId));
        entry.setRemovedAt(Instant.now());
        LeagueTeamRoster saved = rosterRepository.save(entry);
        eventPublisher.publishEvent(new LeagueTeamRosterChangedEvent(
                team.getId(), league.getId(), List.of(), List.of(playerId), principal.id()));
        return saved;
    }

    @Override
    @Transactional
    public SwapLeagueTeamPlayerResult swapTeamPlayer(
            Long teamId, Long fromPlayerId, Long toPlayerId, PlaygroundPrincipal principal) {
        // Self-swap would soft-remove and re-insert the same (team, player) active row in one tx.
        // PostgreSQL evaluates the partial unique index per-statement, so even with flush ordering
        // the INSERT sees the still-visible UPDATE of the same logical key and trips the index.
        if (Objects.equals(fromPlayerId, toPlayerId)) {
            throw new IllegalArgumentException("fromPlayerId and toPlayerId must differ (got " + fromPlayerId + ")");
        }

        LeagueTeam team = requireTeam(teamId);
        Season season = requireSeason(team.getSeasonId());
        League league = requireLeague(season.getLeagueId());
        assertLeagueAllowed(
                principal,
                teamResource(team.getId(), attrsFor(league)),
                league.getId(),
                PlaygroundResourceAction.UPDATE);
        ownerArchiveGate.requireNotArchived(OwnerType.LEAGUE, league.getId());
        requireTeamNotArchived(team);

        LeaguePlayer toPlayer = requireById(toPlayerId);
        if (!toPlayer.getLeagueId().equals(league.getId())) {
            throw new CrossLeaguePlayerException(toPlayer.getId(), league.getId());
        }

        // Ordered writes: soft-remove fromPlayer first, then insert toPlayer. The partial unique
        // index on (team_id, player_id) WHERE removed_at IS NULL cannot trip within the
        // transaction because at most one active row per player exists at a time.
        LeagueTeamRoster fromEntry = rosterRepository
                .findByTeamIdAndPlayerIdAndRemovedAtIsNull(team.getId(), fromPlayerId)
                .orElseThrow(() -> new IllegalStateException(
                        "No active roster entry for team " + team.getId() + " player " + fromPlayerId));
        fromEntry.setRemovedAt(Instant.now());
        LeagueTeamRoster removed = rosterRepository.save(fromEntry);

        LeagueTeamRoster newEntry = new LeagueTeamRoster();
        newEntry.setTeamId(team.getId());
        newEntry.setPlayerId(toPlayer.getId());
        newEntry.setAddedAt(Instant.now());
        LeagueTeamRoster added = rosterRepository.save(newEntry);

        eventPublisher.publishEvent(new LeagueTeamRosterChangedEvent(
                team.getId(), league.getId(), List.of(toPlayer.getId()), List.of(fromPlayerId), principal.id()));
        eventPublisher.publishEvent(new LeaguePlayerSwappedEvent(
                team.getId(), league.getId(), fromPlayerId, toPlayer.getId(), principal.id()));
        return new SwapLeagueTeamPlayerResult(removed, added);
    }

    @Override
    @Transactional
    public LeaguePlayer removePlayer(Long playerId, PlaygroundPrincipal principal) {
        LeaguePlayer player = requireById(playerId);
        League league = requireLeague(player.getLeagueId());
        assertLeagueAllowed(
                principal,
                playerResource(player.getId(), attrsFor(league)),
                league.getId(),
                PlaygroundResourceAction.REMOVE);
        ownerArchiveGate.requireNotArchived(OwnerType.LEAGUE, league.getId());

        if (player.getStatus() == PlayerStatus.REMOVED) {
            return player;
        }
        // Cascade: soft-remove any active roster entries so the team-roster uniqueness invariant
        // doesn't leave dangling active references to a REMOVED player.
        List<LeagueTeamRoster> active = rosterRepository.findByPlayerIdAndRemovedAtIsNull(player.getId());
        Instant now = Instant.now();
        for (LeagueTeamRoster entry : active) {
            entry.setRemovedAt(now);
            rosterRepository.save(entry);
            eventPublisher.publishEvent(new LeagueTeamRosterChangedEvent(
                    entry.getTeamId(), league.getId(), List.of(), List.of(player.getId()), principal.id()));
        }
        player.setStatus(PlayerStatus.REMOVED);
        LeaguePlayer saved = playerRepository.save(player);
        eventPublisher.publishEvent(
                new LeaguePlayerRemovedEvent(saved.getId(), league.getId(), saved.getUserId(), principal.id()));
        return saved;
    }

    @Override
    @Transactional
    public LeaguePlayer createOrReactivatePlayer(Long leagueId, Long userId, String displayName) {
        Optional<LeaguePlayer> existing = playerRepository.findByLeagueIdAndUserId(leagueId, userId);
        LeaguePlayer player;
        if (existing.isPresent()) {
            player = existing.get();
            if (player.getStatus() == PlayerStatus.ACTIVE) {
                return player;
            }
            player.setStatus(PlayerStatus.ACTIVE);
            if (displayName != null) {
                player.setDisplayName(displayName);
            }
        } else {
            player = new LeaguePlayer();
            player.setLeagueId(leagueId);
            player.setUserId(userId);
            player.setDisplayName(displayName);
            player.setStatus(PlayerStatus.ACTIVE);
        }
        LeaguePlayer saved = playerRepository.save(player);
        eventPublisher.publishEvent(
                new LeaguePlayerAddedEvent(saved.getId(), leagueId, userId, saved.getDisplayName(), userId));
        return saved;
    }

    /** Facade bridge — PR-4 invitation accept flow delegates into the typed service method. */
    @Override
    @Transactional
    public void createOrReactivate(long leagueId, long userId, String displayName) {
        createOrReactivatePlayer(leagueId, userId, displayName);
    }

    @Override
    @Transactional(readOnly = true)
    public LeaguePlayer requireById(Long playerId) {
        return playerRepository.findById(playerId).orElseThrow(() -> new LeaguePlayerNotFoundException(playerId));
    }

    @Override
    @Transactional(readOnly = true)
    public Window<LeaguePlayer> findByLeague(Long leagueId, Scrollable scrollable) {
        return playerRepository.findByLeagueIdAndStatus(
                leagueId, PlayerStatus.ACTIVE, scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    @Transactional(readOnly = true)
    public List<LeaguePlayer> findAllByIds(Collection<Long> ids) {
        return ids.isEmpty() ? List.of() : playerRepository.findByIdIn(ids);
    }

    private LeagueTeam requireTeam(Long teamId) {
        return teamRepository.findById(teamId).orElseThrow(() -> new LeagueTeamNotFoundException(teamId));
    }

    private void requireTeamNotArchived(LeagueTeam team) {
        if (team.getArchivedAt() != null) {
            throw new ArchivedLeagueTeamException(team.getId());
        }
    }

    private Season requireSeason(Long seasonId) {
        return seasonRepository.findById(seasonId).orElseThrow(() -> new SeasonNotFoundException(seasonId));
    }

    private League requireLeague(Long leagueId) {
        return leagueRepository.findById(leagueId).orElseThrow(() -> new LeagueNotFoundException(leagueId));
    }

    /**
     * Runs the Cerbos check and translates a denial into a typed {@link InsufficientLeagueRoleException}
     * (carrying the leagueId) so {@code LeaguePlayerController} maps it to the {@code
     * InsufficientLeagueRoleError} union member instead of letting a raw {@code AccessDeniedException}
     * escape as a top-level FORBIDDEN error outside the result union.
     */
    private void assertLeagueAllowed(
            PlaygroundPrincipal principal,
            PermissionResource resource,
            Long leagueId,
            PlaygroundResourceAction action) {
        try {
            permissionContext.assertAllowed(principal, resource, action);
        } catch (AccessDeniedException e) {
            throw new InsufficientLeagueRoleException(leagueId, "LEAGUE_ADMIN");
        }
    }

    private PermissionResource resource(String kind, Long id, Map<String, PermissionAttribute> attrs) {
        return PermissionResource.builder()
                .kind(kind)
                .id(id == null ? null : id.toString())
                .attributes(attrs)
                .build();
    }

    private PermissionResource playerResource(Long id, Map<String, PermissionAttribute> attrs) {
        return resource(LEAGUE_PLAYER_RESOURCE_KIND, id, attrs);
    }

    private PermissionResource teamResource(Long id, Map<String, PermissionAttribute> attrs) {
        return resource(LEAGUE_TEAM_RESOURCE_KIND, id, attrs);
    }

    private Map<String, PermissionAttribute> attrsFor(League league) {
        return Map.of(
                "leagueId", PermissionAttribute.stringValue(league.getId().toString()),
                "organizationId",
                        PermissionAttribute.stringValue(
                                league.getOrganizationId().toString()),
                "leagueVisibility",
                        PermissionAttribute.stringValue(league.getVisibility().name()));
    }
}
