package com.wilton.playground.user.service.impl;

import static com.wilton.playground.common.util.ArgumentValueUtil.callIfNotOmitted;
import static com.wilton.playground.common.util.ArgumentValueUtil.callIfNotOmittedRejectNull;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.InputNotAcceptedException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.repository.AdvisoryLock;
import com.wilton.playground.common.repository.keyset.KeysetConfig;
import com.wilton.playground.common.repository.keyset.KeysetQueryBuilder;
import com.wilton.playground.common.repository.keyset.KeysetWindows;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.user.domain.Age;
import com.wilton.playground.user.domain.Person;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.domain.SignInRemoval;
import com.wilton.playground.user.repository.PersonRepository;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.repository.SignInRemovalRepository;
import com.wilton.playground.user.service.AccountState;
import com.wilton.playground.user.service.PlaygroundUserService;
import com.wilton.playground.user.service.dto.UpdateAthleticProfileRequest;
import com.wilton.playground.user.service.dto.UpdateUserRequest;
import com.wilton.playground.user.service.dto.UserSearchResult;
import com.wilton.playground.user.service.dto.event.UserCreatedApplicationEvent;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataAccessException;
import org.springframework.data.domain.Window;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.annotation.Transactional;

@Service
class PlaygroundUserServiceImpl implements PlaygroundUserService {
    private static final Logger log = LoggerFactory.getLogger(PlaygroundUserServiceImpl.class);

    private final PlaygroundUserRepository playgroundUserRepository;
    private final PersonRepository personRepository;
    private final SignInRemovalRepository signInRemovalRepository;
    private final EntityManager entityManager;
    private final AdvisoryLock advisoryLock;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;

    private static final String SEARCH_RANK_SQL = """
                    (CASE
                        WHEN strpos(visible.names, '| ' || typed.text || ' |') > 0 THEN 4
                        WHEN visible.names LIKE ALL (typed.beginnings) THEN 2
                        ELSE 0
                    END + CASE WHEN f.id IS NOT NULL THEN 1 ELSE 0 END)""";

    private static final String SEARCH_USERS_QUERY = """
                    SELECT u.id, SEARCH_RANK_SQL AS rank
                    FROM (
                        SELECT
                            max(text) AS text,
                            array_agg('% ' || word || '%') AS beginnings,
                            array_agg(
                                CASE WHEN length(word) < 3 THEN '% ' ELSE '%' END || word || '%'
                                ORDER BY length(word) DESC
                            ) AS patterns
                        FROM (
                            SELECT DISTINCT text, word
                            FROM search_text(:query) AS text
                            CROSS JOIN string_to_table(text, ' ') AS word
                        ) words
                        HAVING max(text) <> ''
                    ) typed
                    CROSS JOIN playground_user u
                    LEFT JOIN follow f ON (
                        f.follower_id IN (:viewerIds) AND f.following_id = u.id
                    )
                    LEFT JOIN user_preferences p ON p.user_id = u.id
                    CROSS JOIN LATERAL (
                        SELECT u.search_names || CASE
                            WHEN f.id IS NOT NULL OR p.profile_visibility IS DISTINCT FROM 'PRIVATE'
                            THEN u.search_real_name
                            ELSE ''
                        END AS names
                    ) visible
                    WHERE (u.id IN (:excludedUserIds)) IS NOT TRUE
                      AND (u.search_names || u.search_real_name) LIKE typed.patterns[1]
                      AND visible.names LIKE ALL (typed.patterns)
                    """.replace("SEARCH_RANK_SQL", SEARCH_RANK_SQL);

    private static final KeysetConfig<UserSearchResult> USER_SEARCH_KEYSET = KeysetConfig.builder(
                    UserSearchResult.class)
            .column("rank", Integer.class)
            .sqlColumn(SEARCH_RANK_SQL)
            .extractor(UserSearchResult::rank)
            .descending()
            .done()
            .column("id", Long.class)
            .sqlColumn("u.id")
            .extractor(UserSearchResult::id)
            .descending()
            .done()
            .build();

    @Autowired
    PlaygroundUserServiceImpl(
            PlaygroundUserRepository playgroundUserRepository,
            PersonRepository personRepository,
            SignInRemovalRepository signInRemovalRepository,
            EntityManager entityManager,
            AdvisoryLock advisoryLock,
            ApplicationEventPublisher eventPublisher) {
        this(
                playgroundUserRepository,
                personRepository,
                signInRemovalRepository,
                entityManager,
                advisoryLock,
                eventPublisher,
                Clock.systemUTC());
    }

    PlaygroundUserServiceImpl(
            PlaygroundUserRepository playgroundUserRepository,
            PersonRepository personRepository,
            SignInRemovalRepository signInRemovalRepository,
            EntityManager entityManager,
            AdvisoryLock advisoryLock,
            ApplicationEventPublisher eventPublisher,
            Clock clock) {
        this.playgroundUserRepository = playgroundUserRepository;
        this.personRepository = personRepository;
        this.signInRemovalRepository = signInRemovalRepository;
        this.entityManager = entityManager;
        this.advisoryLock = advisoryLock;
        this.eventPublisher = eventPublisher;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<PlaygroundUser> getUser(Long id, PlaygroundPrincipal principal) {
        return playgroundUserRepository.findById(id);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<PlaygroundUser> getByKeycloakSub(String keycloakSub) {
        return playgroundUserRepository.findByKeycloakSub(keycloakSub);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<PlaygroundUser> getUserByUsername(String username, PlaygroundPrincipal principal) {
        return playgroundUserRepository.findByUsername(username);
    }

    @Override
    @Transactional(readOnly = true)
    public PlaygroundUser getUserStrict(Long id, PlaygroundPrincipal principal) {
        return getUser(id, principal).orElseThrow(() -> new ResourceNotFoundException("user", "id", id));
    }

    @Override
    @Transactional(readOnly = true)
    public PlaygroundUser getUserByUsernameStrict(String username, PlaygroundPrincipal principal)
            throws ResourceNotFoundException {
        return getUserByUsername(username, principal)
                .orElseThrow(() -> new ResourceNotFoundException("user", "username", username));
    }

    @Override
    @Transactional(readOnly = true)
    public Window<PlaygroundUser> getUsers(Collection<Long> ids, Scrollable scrollable, PlaygroundPrincipal principal) {
        return playgroundUserRepository.findByIdIn(ids, scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    @Transactional(readOnly = true)
    public Window<PlaygroundUser> searchUsers(
            String query, Scrollable scrollable, PlaygroundPrincipal principal, BlockedUserContext blockedUserContext) {
        List<Long> viewerIds = principal == null ? List.of() : List.of(principal.id());

        List<Long> excludedUserIds = new ArrayList<>(viewerIds);
        excludedUserIds.addAll(BlockedUserContext.orEmpty(blockedUserContext).getBlockedUserIds());

        Window<UserSearchResult> searchResults = KeysetWindows.execute(
                scrollable,
                USER_SEARCH_KEYSET,
                (condition, fetchLimit) -> KeysetQueryBuilder.create(entityManager)
                        .sql(SEARCH_USERS_QUERY)
                        .keysetCondition(condition)
                        .orderBy(USER_SEARCH_KEYSET)
                        .limit(fetchLimit)
                        .parameter("query", query)
                        .parameter("viewerIds", viewerIds)
                        .parameter("excludedUserIds", excludedUserIds)
                        .resultClass(UserSearchResult.class)
                        .execute());

        List<Long> userIds = searchResults.stream().map(UserSearchResult::id).toList();

        Map<Long, PlaygroundUser> userMap = playgroundUserRepository.findAllById(userIds).stream()
                .collect(Collectors.toMap(PlaygroundUser::getId, Function.identity()));
        return searchResults.map(result -> userMap.get(result.id()));
    }

    @Override
    @Transactional(readOnly = true)
    public AccountState stateWithoutAccount(Jwt jwt) {
        return signInRemovalRepository.existsById(jwt.getSubject())
                ? AccountState.SIGN_IN_ENDED
                : AccountState.NEEDS_BIRTH_DATE;
    }

    @Override
    @Transactional
    public AccountState openAccount(Jwt jwt, LocalDate birthDate) {
        String keycloakSub = jwt.getSubject();
        advisoryLock.lock(List.of("new-user:" + keycloakSub));
        if (signInRemovalRepository.existsById(keycloakSub)) {
            return AccountState.SIGN_IN_ENDED;
        }
        if (playgroundUserRepository.findByKeycloakSub(keycloakSub).isPresent()) {
            return AccountState.ACTIVE;
        }
        LocalDate today = LocalDate.now(clock);
        if (!Age.canBeTheBirthDateOfSomebody(birthDate, today)) {
            throw new InputNotAcceptedException();
        }
        if (!Age.isOldEnoughForAnAccount(birthDate, today)) {
            signInRemovalRepository.save(new SignInRemoval(keycloakSub));
            return AccountState.SIGN_IN_ENDED;
        }
        createUser(jwt, birthDate);
        return AccountState.ACTIVE;
    }

    private void createUser(Jwt jwt, LocalDate birthDate) {
        PlaygroundUser playgroundUser = new PlaygroundUser();
        playgroundUser.setKeycloakSub(jwt.getSubject());
        playgroundUser.setBirthDate(birthDate);
        playgroundUser.setUsername(SecurityUtil.getPrincipalUsername(jwt));
        playgroundUser.setEmail(SecurityUtil.getPrincipalEmail(jwt));
        playgroundUser.setFirstName(SecurityUtil.getPrincipalFirstName(jwt));
        playgroundUser.setLastName(SecurityUtil.getPrincipalLastName(jwt));
        playgroundUser.setDisplayName(playgroundUser.getUsername());

        releaseUsernameHeldByAnother(playgroundUser.getUsername(), jwt);
        PlaygroundUser saved = playgroundUserRepository.save(playgroundUser);
        personRepository.save(Person.ofAccount(saved.getId()));
        eventPublisher.publishEvent(new UserCreatedApplicationEvent(saved.getId()));
    }

    private void releaseUsernameHeldByAnother(String username, Jwt jwt) {
        String placeholder = "former-" + UUID.randomUUID().toString().substring(0, 8);
        playgroundUserRepository.releaseUsernameHeldByAnother(
                username, jwt.getSubject(), jwt.getIssuedAt(), placeholder);
    }

    @Override
    public PlaygroundUser syncWithToken(PlaygroundUser user, Jwt jwt) {
        if (jwt.getIssuedAt().isBefore(user.getLastModifiedDate())) {
            return user;
        }
        String username = claimOrStored(SecurityUtil.getPrincipalUsername(jwt), user.getUsername());
        String email = SecurityUtil.isEmailVerified(jwt)
                ? claimOrStored(SecurityUtil.getPrincipalEmail(jwt), user.getEmail())
                : user.getEmail();
        String firstName = claimOrStored(SecurityUtil.getPrincipalFirstName(jwt), user.getFirstName());
        String lastName = claimOrStored(SecurityUtil.getPrincipalLastName(jwt), user.getLastName());

        try {
            if (!Objects.equals(username, user.getUsername())) {
                releaseUsernameHeldByAnother(username, jwt);
                if (playgroundUserRepository.existsByUsernameAndIdNot(username, user.getId())) {
                    log.debug("The username of the token belongs to another user; keeping the stored one");
                    username = user.getUsername();
                }
            }
            if (Objects.equals(username, user.getUsername())
                    && Objects.equals(email, user.getEmail())
                    && Objects.equals(firstName, user.getFirstName())
                    && Objects.equals(lastName, user.getLastName())) {
                return user;
            }
            playgroundUserRepository.updateTokenFields(user.getId(), username, email, firstName, lastName);
        } catch (DataAccessException | TransactionException e) {
            log.warn(
                    "Could not store the profile of the token: {}", e.getClass().getSimpleName());
            return user;
        }

        user.setUsername(username);
        user.setEmail(email);
        user.setFirstName(firstName);
        user.setLastName(lastName);
        return user;
    }

    private static String claimOrStored(String claim, String stored) {
        return claim != null ? claim : stored;
    }

    @Override
    @Transactional
    public PlaygroundUser updateUser(UpdateUserRequest request, PlaygroundPrincipal principal) {
        PlaygroundUser user = playgroundUserRepository
                .findById(principal.id())
                .orElseThrow(() -> new ResourceNotFoundException("user", "id", principal.id()));
        callIfNotOmitted(request.getBiography(), user::setBiography);
        callIfNotOmittedRejectNull(request.getDisplayName(), user::setDisplayName, "displayName");
        return playgroundUserRepository.save(user);
    }

    @Override
    @Transactional
    public PlaygroundUser updateAthleticProfile(UpdateAthleticProfileRequest request, PlaygroundPrincipal principal) {
        PlaygroundUser user = playgroundUserRepository
                .findById(principal.id())
                .orElseThrow(() -> new ResourceNotFoundException("user", "id", principal.id()));
        callIfNotOmitted(request.getBirthDate(), user::setBirthDate);
        callIfNotOmitted(request.getHeight(), user::setHeight);
        callIfNotOmitted(request.getWeight(), user::setWeight);
        callIfNotOmittedRejectNull(
                request.getAthleticProfileVisibility(),
                user::setAthleticProfileVisibility,
                "athleticProfileVisibility");
        return playgroundUserRepository.save(user);
    }
}
