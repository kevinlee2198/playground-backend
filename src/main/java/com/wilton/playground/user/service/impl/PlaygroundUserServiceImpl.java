package com.wilton.playground.user.service.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.repository.keyset.KeysetConfig;
import com.wilton.playground.common.repository.keyset.KeysetQueryBuilder;
import com.wilton.playground.common.repository.keyset.KeysetWindows;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.PlaygroundUserService;
import com.wilton.playground.user.service.dto.UserSearchResult;
import jakarta.persistence.EntityManager;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Window;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PlaygroundUserServiceImpl implements PlaygroundUserService {
    private final PlaygroundUserRepository playgroundUserRepository;
    private final EntityManager entityManager;

    private static final String SEARCH_USERS_QUERY =
            """
                    SELECT                                                                                                                                                                                                                \s
                        u.id,                                                                                                                                                                                                             \s
                        u.email,                                                                                                                                                                                                          \s
                        u.first_name AS firstName,                                                                                                                                                                                        \s
                        u.last_name AS lastName,                                                                                                                                                                                          \s
                        u.display_name AS displayName,                                                                                                                                                                                    \s
                        GREATEST(                                                                                                                                                                                                         \s
                            similarity(:query, COALESCE(u.first_name, '')),                                                                                                                                                               \s
                            similarity(:query, COALESCE(u.last_name, '')),                                                                                                                                                                \s
                            similarity(:query, COALESCE(u.display_name, '')),                                                                                                                                                             \s
                            similarity(:query, COALESCE(u.email, ''))                                                                                                                                                                     \s
                        ) AS similarityScore                                                                                                                                                                                              \s
                    FROM playground_user u                                                                                                                                                                                                \s
                    WHERE u.id <> :excludedUserId                                                                                                                                                                                         \s
                      AND (                                                                                                                                                                                                               \s
                          u.first_name || ' ' ||                                                                                                                                                                                          \s
                          u.last_name || ' ' ||                                                                                                                                                                                           \s
                          COALESCE(u.display_name, '') || ' ' ||                                                                                                                                                                          \s
                          COALESCE(u.email, '')                                                                                                                                                                                           \s
                      ) % :query
                    """;

    // Define keyset config (can be a constant)
    private static final KeysetConfig<UserSearchResult> USER_SEARCH_KEYSET = KeysetConfig.builder(
                    UserSearchResult.class)
            .column("similarity_score", Double.class)
            .sqlColumn("similarityScore")
            .extractor(UserSearchResult::similarityScore)
            .descending()
            .nullsLast()
            .done()
            .column("id", String.class)
            .extractor(UserSearchResult::id)
            .descending()
            .done()
            .build();

    @Autowired
    public PlaygroundUserServiceImpl(PlaygroundUserRepository playgroundUserRepository, EntityManager entityManager) {
        this.playgroundUserRepository = playgroundUserRepository;
        this.entityManager = entityManager;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<PlaygroundUser> getUser(String id) {
        return playgroundUserRepository.findById(id);
    }

    @Override
    @Transactional(readOnly = true)
    public PlaygroundUser getUserStrict(String id) {
        return getUser(id).orElseThrow(() -> new ResourceNotFoundException("user", "id", id));
    }

    @Override
    @Transactional(readOnly = true)
    public Window<PlaygroundUser> getUsers(Collection<String> ids, Scrollable scrollable) {
        return playgroundUserRepository.findByIdIn(ids, scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    @Transactional(readOnly = true)
    public Window<PlaygroundUser> searchUsers(String query, Scrollable scrollable, PlaygroundPrincipal principal) {
        // Exclude the current user from search results
        String excludedUserId = principal != null ? principal.id() : "";
        Window<UserSearchResult> searchResults = KeysetWindows.execute(
                scrollable, USER_SEARCH_KEYSET, (condition, fetchLimit) -> KeysetQueryBuilder.create(entityManager)
                        .sql(SEARCH_USERS_QUERY)
                        .keysetCondition(condition)
                        .orderBy(USER_SEARCH_KEYSET)
                        .limit(fetchLimit)
                        .parameter("query", query)
                        .parameter("excludedUserId", excludedUserId)
                        .resultClass(UserSearchResult.class)
                        .execute());

        List<String> userIds = searchResults.stream().map(UserSearchResult::id).toList();

        Map<String, PlaygroundUser> userMap = playgroundUserRepository.findAllById(userIds).stream()
                .collect(Collectors.toMap(PlaygroundUser::getId, Function.identity()));
        return searchResults.map(result -> userMap.get(result.id()));
    }

    @Override
    @Transactional
    public PlaygroundUser createUser(Jwt jwt) {
        PlaygroundUser playgroundUser = new PlaygroundUser();
        playgroundUser.setId(jwt.getSubject());
        playgroundUser.setEmail(SecurityUtil.getPrincipalEmail(jwt));
        playgroundUser.setFirstName(SecurityUtil.getPrincipalFirstName(jwt));
        playgroundUser.setLastName(SecurityUtil.getPrincipalLastName(jwt));
        playgroundUser.setDisplayName(playgroundUser.getEmail());

        return playgroundUserRepository.save(playgroundUser);
    }
}
