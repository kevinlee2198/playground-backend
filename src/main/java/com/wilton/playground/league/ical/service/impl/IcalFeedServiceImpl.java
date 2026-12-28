package com.wilton.playground.league.ical.service.impl;

import com.wilton.playground.common.domain.geo.Address;
import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.common.domain.geo.PlaceDetails;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityConstants;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import com.wilton.playground.core.service.GamePlaces;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.Venues;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.casual.repository.GameSeriesRepository;
import com.wilton.playground.league.casual.repository.GroupRepository;
import com.wilton.playground.league.casual.service.GameSeriesService;
import com.wilton.playground.league.casual.service.dto.GameSeriesOccurrence;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.repository.OrganizationRepository;
import com.wilton.playground.league.competition.repository.SeasonRepository;
import com.wilton.playground.league.ical.service.IcalFeedService;
import com.wilton.playground.league.ical.service.IcalFeedTokenCodec;
import com.wilton.playground.league.ical.service.dto.IcalCalendar;
import com.wilton.playground.league.ical.service.dto.IcalEvent;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.ResourceKinds;
import com.wilton.playground.user.service.UserIcalTokenService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Service
class IcalFeedServiceImpl implements IcalFeedService {

    static final Duration WINDOW = Duration.ofDays(90);
    static final Duration DEFAULT_DURATION = Duration.ofHours(2);

    private static final String UID_DOMAIN = "@sports-playground.fyi";

    private static final Logger log = LoggerFactory.getLogger(IcalFeedServiceImpl.class);

    private final UserIcalTokenService userIcalTokenService;
    private final IcalFeedTokenCodec tokenCodec;
    private final OrganizationRepository organizationRepository;
    private final LeagueRepository leagueRepository;
    private final SeasonRepository seasonRepository;
    private final GroupRepository groupRepository;
    private final GameSeriesRepository gameSeriesRepository;
    private final GameSeriesService gameSeriesService;
    private final GameService gameService;
    private final GamePlaces gamePlaces;
    private final Venues venues;
    private final GameRepository gameRepository;
    private final TeamInstanceRepository teamInstanceRepository;
    private final LeaguePermissionContext permissionContext;
    private final String webBaseUrl;
    private final Clock clock;

    @Autowired
    IcalFeedServiceImpl(
            UserIcalTokenService userIcalTokenService,
            IcalFeedTokenCodec tokenCodec,
            OrganizationRepository organizationRepository,
            LeagueRepository leagueRepository,
            SeasonRepository seasonRepository,
            GroupRepository groupRepository,
            GameSeriesRepository gameSeriesRepository,
            GameSeriesService gameSeriesService,
            GameService gameService,
            GamePlaces gamePlaces,
            Venues venues,
            GameRepository gameRepository,
            TeamInstanceRepository teamInstanceRepository,
            LeaguePermissionContext permissionContext,
            @Value("${playground.web-base-url}") String webBaseUrl) {
        this(
                userIcalTokenService,
                tokenCodec,
                organizationRepository,
                leagueRepository,
                seasonRepository,
                groupRepository,
                gameSeriesRepository,
                gameSeriesService,
                gameService,
                gamePlaces,
                venues,
                gameRepository,
                teamInstanceRepository,
                permissionContext,
                webBaseUrl,
                Clock.systemUTC());
    }

    IcalFeedServiceImpl(
            UserIcalTokenService userIcalTokenService,
            IcalFeedTokenCodec tokenCodec,
            OrganizationRepository organizationRepository,
            LeagueRepository leagueRepository,
            SeasonRepository seasonRepository,
            GroupRepository groupRepository,
            GameSeriesRepository gameSeriesRepository,
            GameSeriesService gameSeriesService,
            GameService gameService,
            GamePlaces gamePlaces,
            Venues venues,
            GameRepository gameRepository,
            TeamInstanceRepository teamInstanceRepository,
            LeaguePermissionContext permissionContext,
            String webBaseUrl,
            Clock clock) {
        this.userIcalTokenService = userIcalTokenService;
        this.tokenCodec = tokenCodec;
        this.organizationRepository = organizationRepository;
        this.leagueRepository = leagueRepository;
        this.seasonRepository = seasonRepository;
        this.groupRepository = groupRepository;
        this.gameSeriesRepository = gameSeriesRepository;
        this.gameSeriesService = gameSeriesService;
        this.gameService = gameService;
        this.gamePlaces = gamePlaces;
        this.venues = venues;
        this.gameRepository = gameRepository;
        this.teamInstanceRepository = teamInstanceRepository;
        this.permissionContext = permissionContext;
        this.webBaseUrl = webBaseUrl;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public IcalCalendar leagueFeed(String token, String orgSlug, String leagueSlug) {
        Optional<League> found = organizationRepository
                .findBySlug(orgSlug)
                .flatMap(org -> leagueRepository.findByOrganizationIdAndSlug(org.getId(), leagueSlug));
        if (found.isEmpty()) {
            return IcalCalendar.empty();
        }
        League league = found.get();
        PlaygroundPrincipal reader = reader(token, OwnerType.LEAGUE, league.getId());
        if (!canRead(reader, OwnerType.LEAGUE, permissionContext.leagueResource(league))) {
            return IcalCalendar.empty();
        }
        Instant now = clock.instant();
        List<Game> games = gameService.getGamesOfLeague(league.getId(), now.minus(WINDOW), now.plus(WINDOW), reader);

        Map<Long, PlaceDetails> places = placesOf(games, reader);
        Map<Long, List<String>> teamNamesByGameId = teamNamesByGameId(games);
        Map<Long, String> seasonNames = new HashMap<>();
        for (Season season : seasonRepository.findAllById(
                games.stream().map(Game::getSeasonId).filter(Objects::nonNull).collect(Collectors.toSet()))) {
            seasonNames.put(season.getId(), season.getName());
        }

        List<IcalEvent> events = new ArrayList<>();
        for (Game game : games) {
            List<String> teams = teamNamesByGameId.getOrDefault(game.getId(), List.of());
            String title = teams.size() == 2 && !teams.contains(null)
                    ? teams.get(0) + " vs " + teams.get(1)
                    : league.getName();
            String context = Stream.of(league.getName(), seasonNames.get(game.getSeasonId()))
                    .filter(Objects::nonNull)
                    .collect(Collectors.joining(" · "));
            events.add(gameEvent(game, gameUid(game), title, context, formatPlace(places.get(game.getId()))));
        }
        return new IcalCalendar(league.getName(), league.getTimezone(), events);
    }

    @Override
    @Transactional(readOnly = true)
    public IcalCalendar groupFeed(String token, String groupSlug) {
        Optional<Group> found = groupRepository.findBySlug(groupSlug);
        if (found.isEmpty()) {
            return IcalCalendar.empty();
        }
        Group group = found.get();
        PlaygroundPrincipal reader = reader(token, OwnerType.GROUP, group.getId());
        if (!canRead(reader, OwnerType.GROUP, groupResource(group))) {
            return IcalCalendar.empty();
        }
        Instant now = clock.instant();
        List<Game> games = gameRepository.findByGroupIdAndStartDateBetweenOrderByStartDateAscIdAsc(
                group.getId(), now.minus(WINDOW), now.plus(WINDOW));
        Map<Long, PlaceDetails> places = placesOf(games, reader);

        Map<Long, GameSeries> seriesById = new HashMap<>();
        for (GameSeries series : gameSeriesRepository.findAllById(games.stream()
                .map(Game::getSourceSeriesId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet()))) {
            seriesById.put(series.getId(), series);
        }

        List<IcalEvent> events = new ArrayList<>();
        for (Game game : games) {
            GameSeries series = seriesById.get(game.getSourceSeriesId());
            String location = formatPlace(places.get(game.getId()));
            if (series == null) {
                events.add(gameEvent(game, gameUid(game), group.getName(), group.getName(), location));
            } else {
                events.add(gameEvent(
                        game,
                        seriesUid(series, game.getSourceOccurrenceDate()),
                        seriesTitle(series, group),
                        group.getName(),
                        location));
            }
        }
        List<GameSeriesOccurrence> occurrences =
                gameSeriesService.expandAllSeriesInWindow(group.getId(), now, now.plus(WINDOW));
        Map<Place, PlaceDetails> seriesPlaces = venues.detailsOf(occurrences.stream()
                .map(occurrence -> occurrence.series().getPlace())
                .filter(Objects::nonNull)
                .collect(Collectors.toSet()));
        for (GameSeriesOccurrence occurrence : occurrences) {
            Place place = occurrence.series().getPlace();
            String location = place == null ? null : formatPlace(seriesPlaces.get(place));
            events.add(occurrenceEvent(occurrence, group, location));
        }
        events.sort(Comparator.comparing(IcalEvent::start).thenComparing(IcalEvent::uid));
        return new IcalCalendar(group.getName(), group.getTimezone(), events);
    }

    private PlaygroundPrincipal reader(String token, OwnerType kind, Long ownerId) {
        return verifiedUserId(token, kind, ownerId)
                .map(IcalFeedServiceImpl::feedPrincipal)
                .orElse(null);
    }

    private boolean canRead(PlaygroundPrincipal reader, OwnerType kind, PermissionResource resource) {
        boolean allowed = permissionContext.isAllowed(reader, resource, PlaygroundResourceAction.READ);
        if (!allowed && reader != null) {
            log.info("ical_feed_read_denied userId={} kind={}", reader.id(), kind);
        }
        return allowed;
    }

    private Optional<Long> verifiedUserId(String token, OwnerType kind, Long ownerId) {
        if (!StringUtils.hasText(token)) {
            return Optional.empty();
        }
        Optional<Long> userId = tokenCodec.userIdOf(token);
        if (userId.isEmpty()) {
            return rejected(null, kind, TokenRejection.MALFORMED);
        }
        Optional<String> icalToken = userIcalTokenService.findIcalToken(userId.get());
        if (icalToken.isEmpty()) {
            return rejected(userId.get(), kind, TokenRejection.NO_ICAL_TOKEN);
        }
        if (!tokenCodec.verify(token, userId.get(), kind, ownerId, icalToken.get())) {
            return rejected(userId.get(), kind, TokenRejection.MAC_MISMATCH);
        }
        return userId;
    }

    private static Optional<Long> rejected(Long userId, OwnerType kind, TokenRejection reason) {
        log.info("ical_feed_token_rejected userId={} kind={} reason={}", userId, kind, reason);
        return Optional.empty();
    }

    private static PlaygroundPrincipal feedPrincipal(Long userId) {
        return new PlaygroundPrincipal(
                userId,
                "",
                "",
                "",
                "",
                "",
                Set.of(new SimpleGrantedAuthority(SecurityConstants.ROLE_PREFIX + "USER")),
                Locale.US,
                new ConcurrentHashMap<>());
    }

    private enum TokenRejection {
        MALFORMED,
        NO_ICAL_TOKEN,
        MAC_MISMATCH
    }

    private Map<Long, PlaceDetails> placesOf(List<Game> games, PlaygroundPrincipal reader) {
        return gamePlaces.placesOf(games.stream().map(Game::getId).toList(), reader);
    }

    private Map<Long, List<String>> teamNamesByGameId(List<Game> games) {
        if (games.isEmpty()) {
            return Map.of();
        }
        return teamInstanceRepository
                .findByGame_IdInOrderBySideNumberAsc(
                        games.stream().map(Game::getId).toList())
                .stream()
                .collect(Collectors.groupingBy(
                        team -> team.getGame().getId(),
                        Collectors.mapping(TeamInstance::getName, Collectors.toList())));
    }

    private IcalEvent gameEvent(Game game, String uid, String title, String context, String location) {
        Instant start = game.getStartDate();
        Instant end = game.getEndDate();
        if (end == null || !end.isAfter(start)) {
            end = start.plus(DEFAULT_DURATION);
        }
        String url = webBaseUrl + "/game/" + game.getId();
        GameStatus status = game.getGameStatus();
        String prefix =
                switch (status) {
                    case CANCELLED -> "Cancelled: ";
                    case FORFEITED -> "Forfeited: ";
                    default -> "";
                };
        return new IcalEvent(
                uid,
                start,
                end,
                prefix + title + " — " + sportName(game.getSportType()),
                description(context, url),
                location,
                url,
                status == GameStatus.CANCELLED || status == GameStatus.FORFEITED);
    }

    private IcalEvent occurrenceEvent(GameSeriesOccurrence occurrence, Group group, String location) {
        GameSeries series = occurrence.series();
        String url = webBaseUrl + "/group/" + group.getSlug();
        return new IcalEvent(
                seriesUid(series, occurrence.localOccurrenceDate()),
                occurrence.startInstant(),
                occurrence.startInstant().plus(Duration.ofMinutes(series.getDurationMinutes())),
                (occurrence.skipped() ? "Cancelled: " : "")
                        + seriesTitle(series, group)
                        + " — "
                        + sportName(series.getSportType()),
                description(group.getName(), url),
                location,
                url,
                occurrence.skipped());
    }

    private static String description(String context, String url) {
        return context + "\n\nOpen in Playground: " + url;
    }

    private static String seriesTitle(GameSeries series, Group group) {
        return Objects.requireNonNullElse(series.getName(), group.getName());
    }

    private static String gameUid(Game game) {
        return "game-" + game.getId() + UID_DOMAIN;
    }

    /** Shared by a virtual occurrence and the game materialized from it, so the event updates in place. */
    private static String seriesUid(GameSeries series, LocalDate date) {
        return "series-" + series.getId() + "-" + date + UID_DOMAIN;
    }

    static String sportName(SportType sportType) {
        String words = sportType.name().replace('_', ' ').toLowerCase(Locale.ROOT);
        return Character.toUpperCase(words.charAt(0)) + words.substring(1);
    }

    private static String formatPlace(PlaceDetails place) {
        if (place == null) {
            return null;
        }
        Address address = place.address();
        Stream<String> addressParts = address == null
                ? Stream.empty()
                : Stream.of(
                        address.street(),
                        address.city(),
                        joinNonBlank(" ", Stream.of(address.state(), address.postalCode())),
                        address.country());
        return joinNonBlank(", ", Stream.concat(Stream.of(place.name(), place.court()), addressParts));
    }

    private static String joinNonBlank(String separator, Stream<String> parts) {
        return parts.filter(p -> nonBlank(p) != null).collect(Collectors.joining(separator));
    }

    private static String nonBlank(String value) {
        return StringUtils.hasText(value) ? value : null;
    }

    private static PermissionResource groupResource(Group group) {
        return PermissionResource.builder()
                .kind(ResourceKinds.GROUP)
                .id(group.getId().toString())
                .attributes(Map.of(
                        "groupId", PermissionAttribute.stringValue(group.getId().toString())))
                .build();
    }
}
