package com.wilton.playground.league.ical.service.impl;

import com.wilton.playground.common.domain.geo.Address;
import com.wilton.playground.common.domain.geo.Location;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityConstants;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.TeamInstanceRepository;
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

@Service
public class IcalFeedServiceImpl implements IcalFeedService {

    static final Duration WINDOW = Duration.ofDays(90);
    /** League games carry no end time; neither may a game whose actual start overran its planned end. */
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
    private final GameRepository gameRepository;
    private final TeamInstanceRepository teamInstanceRepository;
    private final LeaguePermissionContext permissionContext;
    private final String webBaseUrl;
    private final Clock clock;

    @Autowired
    public IcalFeedServiceImpl(
            UserIcalTokenService userIcalTokenService,
            IcalFeedTokenCodec tokenCodec,
            OrganizationRepository organizationRepository,
            LeagueRepository leagueRepository,
            SeasonRepository seasonRepository,
            GroupRepository groupRepository,
            GameSeriesRepository gameSeriesRepository,
            GameSeriesService gameSeriesService,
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
        this.gameRepository = gameRepository;
        this.teamInstanceRepository = teamInstanceRepository;
        this.permissionContext = permissionContext;
        this.webBaseUrl = webBaseUrl;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public IcalCalendar leagueFeed(String token, String orgSlug, String leagueSlug) {
        Optional<League> readable = organizationRepository
                .findBySlug(orgSlug)
                .flatMap(org -> leagueRepository.findByOrganizationIdAndSlug(org.getId(), leagueSlug))
                .filter(l -> canRead(token, OwnerType.LEAGUE, l.getId(), permissionContext.leagueResource(l)));
        if (readable.isEmpty()) {
            return IcalCalendar.empty();
        }
        League league = readable.get();
        Instant now = clock.instant();
        List<Game> games = gameRepository.findWithLocationByLeagueIdAndStartDateBetweenOrderByStartDateAscIdAsc(
                league.getId(), now.minus(WINDOW), now.plus(WINDOW));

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
            events.add(gameEvent(game, gameUid(game), title, context, formatLocation(game.getLocation())));
        }
        return new IcalCalendar(league.getName(), league.getTimezone(), events);
    }

    @Override
    @Transactional(readOnly = true)
    public IcalCalendar groupFeed(String token, String groupSlug) {
        Optional<Group> readable = groupRepository
                .findBySlug(groupSlug)
                .filter(g -> canRead(token, OwnerType.GROUP, g.getId(), groupResource(g)));
        if (readable.isEmpty()) {
            return IcalCalendar.empty();
        }
        Group group = readable.get();
        Instant now = clock.instant();
        List<Game> games = gameRepository.findWithLocationByGroupIdAndStartDateBetweenOrderByStartDateAscIdAsc(
                group.getId(), now.minus(WINDOW), now.plus(WINDOW));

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
            String location = formatLocation(game.getLocation());
            if (series == null) {
                events.add(gameEvent(game, gameUid(game), group.getName(), group.getName(), location));
            } else {
                events.add(gameEvent(
                        game,
                        seriesUid(series, game.getSourceOccurrenceDate()),
                        seriesTitle(series, group),
                        group.getName(),
                        location != null ? location : nonBlank(series.getLocationName())));
            }
        }
        // Future only: an unmaterialized past date was never a game.
        for (GameSeriesOccurrence occurrence :
                gameSeriesService.expandAllSeriesInWindow(group.getId(), group.getTimezone(), now, now.plus(WINDOW))) {
            events.add(occurrenceEvent(occurrence, group));
        }
        events.sort(Comparator.comparing(IcalEvent::start).thenComparing(IcalEvent::uid));
        return new IcalCalendar(group.getName(), group.getTimezone(), events);
    }

    /**
     * Live Cerbos READ of an existing feed owner, as the token's user when the token is scoped to this {@code (kind,
     * ownerId)} and signed over the user's current iCal token; otherwise as anonymous. Logs at most one INFO line.
     */
    private boolean canRead(String token, OwnerType kind, Long ownerId, PermissionResource resource) {
        Optional<Long> userId = verifiedUserId(token, kind, ownerId);
        PlaygroundPrincipal principal =
                userId.map(IcalFeedServiceImpl::feedPrincipal).orElseGet(SecurityUtil::getAnonymousUser);
        boolean allowed = permissionContext.isAllowed(principal, resource, PlaygroundResourceAction.READ);
        if (!allowed && userId.isPresent()) {
            log.info("ical_feed_read_denied userId={} kind={}", userId.get(), kind);
        }
        return allowed;
    }

    /** Empty, without logging, when there is no token: tokenless PUBLIC feeds are not a rejection. */
    private Optional<Long> verifiedUserId(String token, OwnerType kind, Long ownerId) {
        if (token == null || token.isBlank()) {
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

    /** Never logs the token or its MAC. */
    private static Optional<Long> rejected(Long userId, OwnerType kind, TokenRejection reason) {
        log.info("ical_feed_token_rejected userId={} kind={} reason={}", userId, kind, reason);
        return Optional.empty();
    }

    /** Only the id matters: Cerbos attributes are loaded from it. */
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

    /** In team-instance id order — home first, since scheduling creates the home team first (no flag is stored). */
    private Map<Long, List<String>> teamNamesByGameId(List<Game> games) {
        if (games.isEmpty()) {
            return Map.of();
        }
        return teamInstanceRepository
                .findByGame_IdIn(games.stream().map(Game::getId).toList())
                .stream()
                .sorted(Comparator.comparing(TeamInstance::getId))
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

    private IcalEvent occurrenceEvent(GameSeriesOccurrence occurrence, Group group) {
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
                nonBlank(series.getLocationName()),
                url,
                occurrence.skipped());
    }

    private static String description(String context, String url) {
        return context + "\n\nOpen in Playground: " + url;
    }

    private static String seriesTitle(GameSeries series, Group group) {
        return series.getName() != null ? series.getName() : group.getName();
    }

    private static String gameUid(Game game) {
        return "game-" + game.getId() + UID_DOMAIN;
    }

    /** Shared by a virtual occurrence and the game materialized from it, so the event updates in place. */
    private static String seriesUid(GameSeries series, LocalDate date) {
        return "series-" + series.getId() + "-" + date + UID_DOMAIN;
    }

    /** {@code PICKLEBALL} → {@code Pickleball}. */
    static String sportName(SportType sportType) {
        String words = sportType.name().replace('_', ' ').toLowerCase(Locale.ROOT);
        return Character.toUpperCase(words.charAt(0)) + words.substring(1);
    }

    /** Name, then {@code street, city, state postalCode, country}; blank parts skipped. Null if nothing. */
    static String formatLocation(Location location) {
        if (location == null) {
            return null;
        }
        Address address = location.getAddress();
        Stream<String> addressParts = address == null
                ? Stream.empty()
                : Stream.of(
                        address.getStreet(),
                        address.getCity(),
                        joinNonBlank(" ", Stream.of(address.getState(), address.getPostalCode())),
                        address.getCountry());
        return nonBlank(joinNonBlank(", ", Stream.concat(Stream.of(location.getName()), addressParts)));
    }

    private static String joinNonBlank(String separator, Stream<String> parts) {
        return parts.filter(p -> nonBlank(p) != null).collect(Collectors.joining(separator));
    }

    private static String nonBlank(String value) {
        return value == null || value.isBlank() ? null : value;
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
