# Account Settings (Backend) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add a `UserPreferences` entity and GraphQL API for account settings — measurement units, notification toggle, email digest frequency, profile visibility, and sport preferences.

**Architecture:** Separate `UserPreferences` entity (1:1 with `PlaygroundUser`), created eagerly on user registration via Spring Event listener. Partial update mutation using `ArgumentValue<T>`. Preferred sports stored via `@ElementCollection` join table. Top-level profile visibility enforcement in User resolvers.

**Tech Stack:** Java 25, Spring Boot 4, Spring GraphQL, JPA/Hibernate, PostgreSQL, Cerbos, JUnit 5/Mockito/Testcontainers

**Spec:** `docs/superpowers/specs/2026-03-25-account-settings-design.md`

**Skills:** @java-best-practice @springboot-patterns @jpa-patterns @graphql-best-practice @springboot-test-driven-development

---

## Task 1: Database Migration + Domain Enums

**Files:**
- Modify: `src/main/resources/db/migration/V1__initial_schema.sql`
- Create: `src/main/java/com/wilton/playground/user/domain/MeasurementUnit.java`
- Create: `src/main/java/com/wilton/playground/user/domain/EmailDigestFrequency.java`
- Create: `src/main/java/com/wilton/playground/user/domain/ProfileVisibility.java`

- [ ] **Step 1: Add sequence and tables to V1 migration**

Add to the Sequences section of `V1__initial_schema.sql`:

```sql
CREATE SEQUENCE user_preferences_seq START WITH 1 INCREMENT BY 50 CACHE 50;
```

Add to the Tables section, after the `user_block` table:

```sql
CREATE TABLE user_preferences
(
    id                     BIGINT PRIMARY KEY DEFAULT nextval('user_preferences_seq'),
    user_id                TEXT         NOT NULL,
    measurement_unit       VARCHAR(20)  NOT NULL DEFAULT 'METRIC',
    notifications_enabled  BOOLEAN      NOT NULL DEFAULT TRUE,
    email_digest_frequency VARCHAR(20)  NOT NULL DEFAULT 'WEEKLY',
    profile_visibility     VARCHAR(20)  NOT NULL DEFAULT 'PUBLIC',
    show_online_status     BOOLEAN      NOT NULL DEFAULT TRUE,
    show_game_history      BOOLEAN      NOT NULL DEFAULT TRUE,
    show_statistics        BOOLEAN      NOT NULL DEFAULT TRUE,
    created_by             TEXT,
    last_modified_by       TEXT,
    created_date           TIMESTAMPTZ,
    last_modified_date     TIMESTAMPTZ,

    CONSTRAINT user_preferences_user_uq UNIQUE (user_id),
    CONSTRAINT fk_user_preferences_user FOREIGN KEY (user_id) REFERENCES playground_user (id) ON DELETE CASCADE
);

CREATE TABLE user_preferred_sport
(
    user_preferences_id BIGINT NOT NULL,
    sport_type          TEXT   NOT NULL,

    PRIMARY KEY (user_preferences_id, sport_type),
    CONSTRAINT fk_user_preferred_sport_prefs FOREIGN KEY (user_preferences_id) REFERENCES user_preferences (id) ON DELETE CASCADE
);
```

- [ ] **Step 2: Create MeasurementUnit enum**

Create `src/main/java/com/wilton/playground/user/domain/MeasurementUnit.java`:

```java
package com.wilton.playground.user.domain;

public enum MeasurementUnit {
    METRIC,
    IMPERIAL
}
```

- [ ] **Step 3: Create EmailDigestFrequency enum**

Create `src/main/java/com/wilton/playground/user/domain/EmailDigestFrequency.java`:

```java
package com.wilton.playground.user.domain;

public enum EmailDigestFrequency {
    DAILY,
    WEEKLY,
    NEVER
}
```

- [ ] **Step 4: Create ProfileVisibility enum**

Create `src/main/java/com/wilton/playground/user/domain/ProfileVisibility.java`:

```java
package com.wilton.playground.user.domain;

public enum ProfileVisibility {
    PUBLIC,
    FRIENDS_ONLY,
    PRIVATE
}
```

- [ ] **Step 5: Verify compilation**

Run: `./gradlew spotlessApply && ./gradlew classes`
Expected: BUILD SUCCESSFUL

- [ ] **Step 6: Commit**

```bash
git add src/main/resources/db/migration/V1__initial_schema.sql \
       src/main/java/com/wilton/playground/user/domain/MeasurementUnit.java \
       src/main/java/com/wilton/playground/user/domain/EmailDigestFrequency.java \
       src/main/java/com/wilton/playground/user/domain/ProfileVisibility.java
git commit -m "feat(user-preferences): add migration, MeasurementUnit, EmailDigestFrequency, ProfileVisibility enums (#79)"
```

---

## Task 2: UserPreferences Entity

**Files:**
- Create: `src/main/java/com/wilton/playground/user/domain/UserPreferences.java`
- Modify: `src/main/java/com/wilton/playground/user/domain/PlaygroundUser.java`

- [ ] **Step 1: Create UserPreferences entity**

Create `src/main/java/com/wilton/playground/user/domain/UserPreferences.java`. Follow the `Player.java` pattern (extends `AbstractAuditingEntity<Long>`, `@SequenceGenerator`, `@OneToOne` to PlaygroundUser):

```java
package com.wilton.playground.user.domain;

import com.wilton.playground.common.core.SportType;
import com.wilton.playground.common.domain.AbstractAuditingEntity;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "user_preferences")
public class UserPreferences extends AbstractAuditingEntity<Long> {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "user_preferences_seq_gen")
    @SequenceGenerator(
            name = "user_preferences_seq_gen",
            sequenceName = "user_preferences_seq",
            allocationSize = 50)
    @Column(name = "id")
    private Long id;

    @NotNull
    @OneToOne
    @JoinColumn(name = "user_id")
    private PlaygroundUser playgroundUser;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "measurement_unit")
    private MeasurementUnit measurementUnit = MeasurementUnit.METRIC;

    @NotNull
    @Column(name = "notifications_enabled")
    private Boolean notificationsEnabled = true;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "email_digest_frequency")
    private EmailDigestFrequency emailDigestFrequency = EmailDigestFrequency.WEEKLY;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "profile_visibility")
    private ProfileVisibility profileVisibility = ProfileVisibility.PUBLIC;

    @NotNull
    @Column(name = "show_online_status")
    private Boolean showOnlineStatus = true;

    @NotNull
    @Column(name = "show_game_history")
    private Boolean showGameHistory = true;

    @NotNull
    @Column(name = "show_statistics")
    private Boolean showStatistics = true;

    @ElementCollection
    @CollectionTable(
            name = "user_preferred_sport",
            joinColumns = @JoinColumn(name = "user_preferences_id"))
    @Column(name = "sport_type")
    @Enumerated(EnumType.STRING)
    private List<SportType> preferredSports = new ArrayList<>();

    public UserPreferences() {}

    @Override
    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public PlaygroundUser getPlaygroundUser() {
        return playgroundUser;
    }

    public void setPlaygroundUser(PlaygroundUser playgroundUser) {
        this.playgroundUser = playgroundUser;
    }

    public MeasurementUnit getMeasurementUnit() {
        return measurementUnit;
    }

    public void setMeasurementUnit(MeasurementUnit measurementUnit) {
        this.measurementUnit = measurementUnit;
    }

    public Boolean getNotificationsEnabled() {
        return notificationsEnabled;
    }

    public void setNotificationsEnabled(Boolean notificationsEnabled) {
        this.notificationsEnabled = notificationsEnabled;
    }

    public EmailDigestFrequency getEmailDigestFrequency() {
        return emailDigestFrequency;
    }

    public void setEmailDigestFrequency(EmailDigestFrequency emailDigestFrequency) {
        this.emailDigestFrequency = emailDigestFrequency;
    }

    public ProfileVisibility getProfileVisibility() {
        return profileVisibility;
    }

    public void setProfileVisibility(ProfileVisibility profileVisibility) {
        this.profileVisibility = profileVisibility;
    }

    public Boolean getShowOnlineStatus() {
        return showOnlineStatus;
    }

    public void setShowOnlineStatus(Boolean showOnlineStatus) {
        this.showOnlineStatus = showOnlineStatus;
    }

    public Boolean getShowGameHistory() {
        return showGameHistory;
    }

    public void setShowGameHistory(Boolean showGameHistory) {
        this.showGameHistory = showGameHistory;
    }

    public Boolean getShowStatistics() {
        return showStatistics;
    }

    public void setShowStatistics(Boolean showStatistics) {
        this.showStatistics = showStatistics;
    }

    public List<SportType> getPreferredSports() {
        return preferredSports;
    }

    public void setPreferredSports(List<SportType> preferredSports) {
        this.preferredSports = preferredSports;
    }
}
```

- [ ] **Step 2: Add relationship to PlaygroundUser**

In `src/main/java/com/wilton/playground/user/domain/PlaygroundUser.java`, add the inverse side of the relationship. Add these imports and field:

```java
import jakarta.persistence.OneToOne;
import jakarta.persistence.FetchType;
```

Add field (after the existing `locale` field):

```java
@OneToOne(mappedBy = "playgroundUser", fetch = FetchType.LAZY)
private UserPreferences userPreferences;

public UserPreferences getUserPreferences() {
    return userPreferences;
}

public void setUserPreferences(UserPreferences userPreferences) {
    this.userPreferences = userPreferences;
}
```

- [ ] **Step 3: Verify compilation**

Run: `./gradlew spotlessApply && ./gradlew classes`
Expected: BUILD SUCCESSFUL

- [ ] **Step 4: Commit**

```bash
git add src/main/java/com/wilton/playground/user/domain/UserPreferences.java \
       src/main/java/com/wilton/playground/user/domain/PlaygroundUser.java
git commit -m "feat(user-preferences): add UserPreferences entity with 1:1 PlaygroundUser relationship (#79)"
```

---

## Task 3: Repository

**Files:**
- Create: `src/main/java/com/wilton/playground/user/repository/UserPreferencesRepository.java`

- [ ] **Step 1: Create UserPreferencesRepository**

Create `src/main/java/com/wilton/playground/user/repository/UserPreferencesRepository.java`. Follow `PlaygroundUserRepository.java` pattern — use derived query method:

```java
package com.wilton.playground.user.repository;

import com.wilton.playground.user.domain.UserPreferences;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserPreferencesRepository extends JpaRepository<UserPreferences, Long> {

    Optional<UserPreferences> findByPlaygroundUserId(String userId);
}
```

- [ ] **Step 2: Verify compilation**

Run: `./gradlew spotlessApply && ./gradlew classes`
Expected: BUILD SUCCESSFUL

- [ ] **Step 3: Commit**

```bash
git add src/main/java/com/wilton/playground/user/repository/UserPreferencesRepository.java
git commit -m "feat(user-preferences): add UserPreferencesRepository (#79)"
```

---

## Task 4: Service DTO + Service

**Files:**
- Create: `src/main/java/com/wilton/playground/user/service/dto/UpdateUserPreferencesRequest.java`
- Create: `src/main/java/com/wilton/playground/user/service/UserPreferencesService.java`
- Create: `src/main/java/com/wilton/playground/user/listener/UserPreferencesAutoCreationListener.java`

- [ ] **Step 1: Create UpdateUserPreferencesRequest**

Create `src/main/java/com/wilton/playground/user/service/dto/UpdateUserPreferencesRequest.java`. Follow `UpdateUserRequest.java` pattern — use `ArgumentValue<T>` for partial updates:

```java
package com.wilton.playground.user.service.dto;

import com.wilton.playground.common.core.SportType;
import com.wilton.playground.user.domain.EmailDigestFrequency;
import com.wilton.playground.user.domain.MeasurementUnit;
import com.wilton.playground.user.domain.ProfileVisibility;
import java.util.List;
import org.springframework.graphql.data.ArgumentValue;

public class UpdateUserPreferencesRequest {

    private ArgumentValue<MeasurementUnit> measurementUnit = ArgumentValue.omitted();
    private ArgumentValue<Boolean> notificationsEnabled = ArgumentValue.omitted();
    private ArgumentValue<EmailDigestFrequency> emailDigestFrequency = ArgumentValue.omitted();
    private ArgumentValue<ProfileVisibility> profileVisibility = ArgumentValue.omitted();
    private ArgumentValue<Boolean> showOnlineStatus = ArgumentValue.omitted();
    private ArgumentValue<Boolean> showGameHistory = ArgumentValue.omitted();
    private ArgumentValue<Boolean> showStatistics = ArgumentValue.omitted();
    private ArgumentValue<List<SportType>> preferredSports = ArgumentValue.omitted();

    public ArgumentValue<MeasurementUnit> getMeasurementUnit() {
        return measurementUnit;
    }

    public void setMeasurementUnit(ArgumentValue<MeasurementUnit> measurementUnit) {
        this.measurementUnit = measurementUnit;
    }

    public ArgumentValue<Boolean> getNotificationsEnabled() {
        return notificationsEnabled;
    }

    public void setNotificationsEnabled(ArgumentValue<Boolean> notificationsEnabled) {
        this.notificationsEnabled = notificationsEnabled;
    }

    public ArgumentValue<EmailDigestFrequency> getEmailDigestFrequency() {
        return emailDigestFrequency;
    }

    public void setEmailDigestFrequency(ArgumentValue<EmailDigestFrequency> emailDigestFrequency) {
        this.emailDigestFrequency = emailDigestFrequency;
    }

    public ArgumentValue<ProfileVisibility> getProfileVisibility() {
        return profileVisibility;
    }

    public void setProfileVisibility(ArgumentValue<ProfileVisibility> profileVisibility) {
        this.profileVisibility = profileVisibility;
    }

    public ArgumentValue<Boolean> getShowOnlineStatus() {
        return showOnlineStatus;
    }

    public void setShowOnlineStatus(ArgumentValue<Boolean> showOnlineStatus) {
        this.showOnlineStatus = showOnlineStatus;
    }

    public ArgumentValue<Boolean> getShowGameHistory() {
        return showGameHistory;
    }

    public void setShowGameHistory(ArgumentValue<Boolean> showGameHistory) {
        this.showGameHistory = showGameHistory;
    }

    public ArgumentValue<Boolean> getShowStatistics() {
        return showStatistics;
    }

    public void setShowStatistics(ArgumentValue<Boolean> showStatistics) {
        this.showStatistics = showStatistics;
    }

    public ArgumentValue<List<SportType>> getPreferredSports() {
        return preferredSports;
    }

    public void setPreferredSports(ArgumentValue<List<SportType>> preferredSports) {
        this.preferredSports = preferredSports;
    }
}
```

- [ ] **Step 2: Write failing test for UserPreferencesService**

Create `src/test/java/com/wilton/playground/user/service/UserPreferencesServiceTest.java`:

```java
package com.wilton.playground.user.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.core.SportType;
import com.wilton.playground.user.domain.EmailDigestFrequency;
import com.wilton.playground.user.domain.MeasurementUnit;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.domain.ProfileVisibility;
import com.wilton.playground.user.domain.UserPreferences;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.repository.UserPreferencesRepository;
import com.wilton.playground.user.service.dto.UpdateUserPreferencesRequest;
import jakarta.persistence.EntityNotFoundException;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.graphql.data.ArgumentValue;

class UserPreferencesServiceTest {

    @Mock
    private UserPreferencesRepository userPreferencesRepository;

    private UserPreferencesService userPreferencesService;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        userPreferencesService = new UserPreferencesService(userPreferencesRepository);
    }

    @Nested
    class GetByUserId {

        @Test
        void returnsPreferencesWhenFound() {
            UserPreferences prefs = new UserPreferences();
            when(userPreferencesRepository.findByPlaygroundUserId("user-1"))
                    .thenReturn(Optional.of(prefs));

            UserPreferences result = userPreferencesService.getByUserId("user-1");

            assertThat(result).isSameAs(prefs);
        }

        @Test
        void throwsWhenNotFound() {
            when(userPreferencesRepository.findByPlaygroundUserId("user-1"))
                    .thenReturn(Optional.empty());

            assertThatThrownBy(() -> userPreferencesService.getByUserId("user-1"))
                    .isInstanceOf(EntityNotFoundException.class);
        }
    }

    @Nested
    class UpdatePreferences {

        @Test
        void updatesOnlyProvidedFields() {
            UserPreferences existing = new UserPreferences();
            existing.setMeasurementUnit(MeasurementUnit.METRIC);
            existing.setNotificationsEnabled(true);
            existing.setEmailDigestFrequency(EmailDigestFrequency.WEEKLY);
            when(userPreferencesRepository.findByPlaygroundUserId("user-1"))
                    .thenReturn(Optional.of(existing));
            when(userPreferencesRepository.save(any(UserPreferences.class)))
                    .thenAnswer(invocation -> invocation.getArgument(0));

            UpdateUserPreferencesRequest request = new UpdateUserPreferencesRequest();
            request.setMeasurementUnit(ArgumentValue.ofNullable(MeasurementUnit.IMPERIAL));
            // leave all other fields omitted

            UserPreferences result =
                    userPreferencesService.updatePreferences("user-1", request);

            assertThat(result.getMeasurementUnit()).isEqualTo(MeasurementUnit.IMPERIAL);
            assertThat(result.getNotificationsEnabled()).isTrue(); // unchanged
            assertThat(result.getEmailDigestFrequency()).isEqualTo(EmailDigestFrequency.WEEKLY); // unchanged
        }

        @Test
        void updatesPreferredSports() {
            UserPreferences existing = new UserPreferences();
            when(userPreferencesRepository.findByPlaygroundUserId("user-1"))
                    .thenReturn(Optional.of(existing));
            when(userPreferencesRepository.save(any(UserPreferences.class)))
                    .thenAnswer(invocation -> invocation.getArgument(0));

            UpdateUserPreferencesRequest request = new UpdateUserPreferencesRequest();
            request.setPreferredSports(
                    ArgumentValue.ofNullable(List.of(SportType.BASKETBALL, SportType.TENNIS)));

            UserPreferences result =
                    userPreferencesService.updatePreferences("user-1", request);

            assertThat(result.getPreferredSports())
                    .containsExactly(SportType.BASKETBALL, SportType.TENNIS);
        }
    }
}
```

- [ ] **Step 3: Run test to verify it fails**

Run: `./gradlew test --tests "com.wilton.playground.user.service.UserPreferencesServiceTest"`
Expected: FAIL — `UserPreferencesService` does not exist yet

- [ ] **Step 4: Create UserPreferencesService**

Create `src/main/java/com/wilton/playground/user/service/UserPreferencesService.java`:

```java
package com.wilton.playground.user.service;

import com.wilton.playground.user.domain.UserPreferences;
import com.wilton.playground.user.repository.UserPreferencesRepository;
import com.wilton.playground.user.service.dto.UpdateUserPreferencesRequest;
import jakarta.persistence.EntityNotFoundException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserPreferencesService {

    private final UserPreferencesRepository userPreferencesRepository;

    @Autowired
    public UserPreferencesService(UserPreferencesRepository userPreferencesRepository) {
        this.userPreferencesRepository = userPreferencesRepository;
    }

    @Transactional(readOnly = true)
    public UserPreferences getByUserId(String userId) {
        return userPreferencesRepository
                .findByPlaygroundUserId(userId)
                .orElseThrow(
                        () ->
                                new EntityNotFoundException(
                                        "UserPreferences not found for user: " + userId));
    }

    @Transactional
    public UserPreferences updatePreferences(String userId, UpdateUserPreferencesRequest request) {
        UserPreferences preferences = getByUserId(userId);

        request.getMeasurementUnit()
                .ifPresent(preferences::setMeasurementUnit);
        request.getNotificationsEnabled()
                .ifPresent(preferences::setNotificationsEnabled);
        request.getEmailDigestFrequency()
                .ifPresent(preferences::setEmailDigestFrequency);
        request.getProfileVisibility()
                .ifPresent(preferences::setProfileVisibility);
        request.getShowOnlineStatus()
                .ifPresent(preferences::setShowOnlineStatus);
        request.getShowGameHistory()
                .ifPresent(preferences::setShowGameHistory);
        request.getShowStatistics()
                .ifPresent(preferences::setShowStatistics);
        request.getPreferredSports()
                .ifPresent(sports -> {
                    if (sports != null) {
                        preferences.setPreferredSports(sports);
                    }
                });

        return userPreferencesRepository.save(preferences);
    }
}
```

- [ ] **Step 5b: Create UserPreferencesAutoCreationListener**

Create `src/main/java/com/wilton/playground/user/listener/UserPreferencesAutoCreationListener.java`. Follows `PlayerAutoCreationListener` pattern exactly:

```java
package com.wilton.playground.user.listener;

import com.wilton.playground.user.domain.UserPreferences;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.repository.UserPreferencesRepository;
import com.wilton.playground.user.service.dto.event.UserCreatedApplicationEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
public class UserPreferencesAutoCreationListener {

    private static final Logger log =
            LoggerFactory.getLogger(UserPreferencesAutoCreationListener.class);

    private final UserPreferencesRepository userPreferencesRepository;
    private final PlaygroundUserRepository playgroundUserRepository;

    @Autowired
    public UserPreferencesAutoCreationListener(
            UserPreferencesRepository userPreferencesRepository,
            PlaygroundUserRepository playgroundUserRepository) {
        this.userPreferencesRepository = userPreferencesRepository;
        this.playgroundUserRepository = playgroundUserRepository;
    }

    @EventListener
    public void onUserCreated(UserCreatedApplicationEvent event) {
        log.info("Creating user preferences for new user: {}", event.userId());
        UserPreferences preferences = new UserPreferences();
        preferences.setPlaygroundUser(playgroundUserRepository.getReferenceById(event.userId()));
        userPreferencesRepository.save(preferences);
    }
}
```

- [ ] **Step 5: Run tests to verify they pass**

Run: `./gradlew spotlessApply && ./gradlew test --tests "com.wilton.playground.user.service.UserPreferencesServiceTest"`
Expected: ALL PASS

- [ ] **Step 6: Commit**

```bash
git add src/main/java/com/wilton/playground/user/service/dto/UpdateUserPreferencesRequest.java \
       src/main/java/com/wilton/playground/user/service/UserPreferencesService.java \
       src/main/java/com/wilton/playground/user/listener/UserPreferencesAutoCreationListener.java \
       src/test/java/com/wilton/playground/user/service/UserPreferencesServiceTest.java
git commit -m "feat(user-preferences): add UserPreferencesService, auto-creation listener, and partial update (#79)"
```

---

## Task 5: GraphQL Schema

**Files:**
- Create: `src/main/resources/graphql/user-preferences.graphqls`

- [ ] **Step 1: Create user-preferences.graphqls**

Create `src/main/resources/graphql/user-preferences.graphqls`:

```graphql
enum MeasurementUnit {
    METRIC
    IMPERIAL
}

enum EmailDigestFrequency {
    DAILY
    WEEKLY
    NEVER
}

enum ProfileVisibility {
    PUBLIC
    FRIENDS_ONLY
    PRIVATE
}

type UserPreferences implements Node {
    id: ID!
    measurementUnit: MeasurementUnit!
    notificationsEnabled: Boolean!
    emailDigestFrequency: EmailDigestFrequency!
    profileVisibility: ProfileVisibility!
    showOnlineStatus: Boolean!
    showGameHistory: Boolean!
    showStatistics: Boolean!
    preferredSports: [SportType!]!
}

input UpdateUserPreferencesInput {
    measurementUnit: MeasurementUnit
    notificationsEnabled: Boolean
    emailDigestFrequency: EmailDigestFrequency
    profileVisibility: ProfileVisibility
    showOnlineStatus: Boolean
    showGameHistory: Boolean
    showStatistics: Boolean
    preferredSports: [SportType!]
}

type UpdateUserPreferencesResponse {
    preferences: UserPreferences!
}

union UpdateUserPreferencesResult = UpdateUserPreferencesResponse

extend type CurrentUser {
    preferences: UserPreferences!
}

extend type Mutation {
    """Update the current user's account preferences. Only provided fields are changed."""
    updateUserPreferences(input: UpdateUserPreferencesInput!): UpdateUserPreferencesResult!
}
```

- [ ] **Step 2: Verify compilation**

Run: `./gradlew spotlessApply && ./gradlew classes`
Expected: BUILD SUCCESSFUL

- [ ] **Step 3: Commit**

```bash
git add src/main/resources/graphql/user-preferences.graphqls
git commit -m "feat(user-preferences): add GraphQL schema with enums, types, and mutation (#79)"
```

---

## Task 6: GraphQL DTOs + Converters

**Files:**
- Create: `src/main/java/com/wilton/playground/user/controller/dto/UserPreferencesGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/user/controller/dto/UpdateUserPreferencesInputGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/user/controller/dto/UpdateUserPreferencesResponseGraphQLDto.java`
- Create: `src/main/java/com/wilton/playground/user/controller/converter/UserPreferencesToUserPreferencesGraphQLDtoConverter.java`
- Create: `src/main/java/com/wilton/playground/user/controller/converter/UpdateUserPreferencesInputGraphQLDtoToUpdateUserPreferencesRequestConverter.java`

- [ ] **Step 1: Create UserPreferencesGraphQLDto**

Create `src/main/java/com/wilton/playground/user/controller/dto/UserPreferencesGraphQLDto.java`:

```java
package com.wilton.playground.user.controller.dto;

import com.wilton.playground.common.core.SportType;
import com.wilton.playground.user.domain.EmailDigestFrequency;
import com.wilton.playground.user.domain.MeasurementUnit;
import com.wilton.playground.user.domain.ProfileVisibility;
import java.util.List;

public class UserPreferencesGraphQLDto {

    private Long id;
    private MeasurementUnit measurementUnit;
    private Boolean notificationsEnabled;
    private EmailDigestFrequency emailDigestFrequency;
    private ProfileVisibility profileVisibility;
    private Boolean showOnlineStatus;
    private Boolean showGameHistory;
    private Boolean showStatistics;
    private List<SportType> preferredSports;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public MeasurementUnit getMeasurementUnit() {
        return measurementUnit;
    }

    public void setMeasurementUnit(MeasurementUnit measurementUnit) {
        this.measurementUnit = measurementUnit;
    }

    public Boolean getNotificationsEnabled() {
        return notificationsEnabled;
    }

    public void setNotificationsEnabled(Boolean notificationsEnabled) {
        this.notificationsEnabled = notificationsEnabled;
    }

    public EmailDigestFrequency getEmailDigestFrequency() {
        return emailDigestFrequency;
    }

    public void setEmailDigestFrequency(EmailDigestFrequency emailDigestFrequency) {
        this.emailDigestFrequency = emailDigestFrequency;
    }

    public ProfileVisibility getProfileVisibility() {
        return profileVisibility;
    }

    public void setProfileVisibility(ProfileVisibility profileVisibility) {
        this.profileVisibility = profileVisibility;
    }

    public Boolean getShowOnlineStatus() {
        return showOnlineStatus;
    }

    public void setShowOnlineStatus(Boolean showOnlineStatus) {
        this.showOnlineStatus = showOnlineStatus;
    }

    public Boolean getShowGameHistory() {
        return showGameHistory;
    }

    public void setShowGameHistory(Boolean showGameHistory) {
        this.showGameHistory = showGameHistory;
    }

    public Boolean getShowStatistics() {
        return showStatistics;
    }

    public void setShowStatistics(Boolean showStatistics) {
        this.showStatistics = showStatistics;
    }

    public List<SportType> getPreferredSports() {
        return preferredSports;
    }

    public void setPreferredSports(List<SportType> preferredSports) {
        this.preferredSports = preferredSports;
    }
}
```

- [ ] **Step 2: Create UpdateUserPreferencesInputGraphQLDto**

Create `src/main/java/com/wilton/playground/user/controller/dto/UpdateUserPreferencesInputGraphQLDto.java`. Use `ArgumentValue<T>` for optional fields (same pattern as `UpdateUserInputGraphQLDto`):

```java
package com.wilton.playground.user.controller.dto;

import com.wilton.playground.common.core.SportType;
import com.wilton.playground.user.domain.EmailDigestFrequency;
import com.wilton.playground.user.domain.MeasurementUnit;
import com.wilton.playground.user.domain.ProfileVisibility;
import java.util.List;
import org.springframework.graphql.data.ArgumentValue;

public record UpdateUserPreferencesInputGraphQLDto(
        ArgumentValue<MeasurementUnit> measurementUnit,
        ArgumentValue<Boolean> notificationsEnabled,
        ArgumentValue<EmailDigestFrequency> emailDigestFrequency,
        ArgumentValue<ProfileVisibility> profileVisibility,
        ArgumentValue<Boolean> showOnlineStatus,
        ArgumentValue<Boolean> showGameHistory,
        ArgumentValue<Boolean> showStatistics,
        ArgumentValue<List<SportType>> preferredSports) {}
```

- [ ] **Step 3: Create UpdateUserPreferencesResponseGraphQLDto**

Create `src/main/java/com/wilton/playground/user/controller/dto/UpdateUserPreferencesResponseGraphQLDto.java`:

```java
package com.wilton.playground.user.controller.dto;

public record UpdateUserPreferencesResponseGraphQLDto(UserPreferencesGraphQLDto preferences) {}
```

- [ ] **Step 4: Create UserPreferencesToUserPreferencesGraphQLDtoConverter**

Create `src/main/java/com/wilton/playground/user/controller/converter/UserPreferencesToUserPreferencesGraphQLDtoConverter.java`:

```java
package com.wilton.playground.user.controller.converter;

import com.wilton.playground.user.controller.dto.UserPreferencesGraphQLDto;
import com.wilton.playground.user.domain.UserPreferences;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;
import org.springframework.stereotype.Component;

@Component
public class UserPreferencesToUserPreferencesGraphQLDtoConverter
        implements Converter<UserPreferences, UserPreferencesGraphQLDto> {

    @Override
    public @Nullable UserPreferencesGraphQLDto convert(UserPreferences source) {
        UserPreferencesGraphQLDto dto = new UserPreferencesGraphQLDto();
        dto.setId(source.getId());
        dto.setMeasurementUnit(source.getMeasurementUnit());
        dto.setNotificationsEnabled(source.getNotificationsEnabled());
        dto.setEmailDigestFrequency(source.getEmailDigestFrequency());
        dto.setProfileVisibility(source.getProfileVisibility());
        dto.setShowOnlineStatus(source.getShowOnlineStatus());
        dto.setShowGameHistory(source.getShowGameHistory());
        dto.setShowStatistics(source.getShowStatistics());
        dto.setPreferredSports(source.getPreferredSports());
        return dto;
    }
}
```

- [ ] **Step 5: Create UpdateUserPreferencesInputGraphQLDtoToUpdateUserPreferencesRequestConverter**

Create `src/main/java/com/wilton/playground/user/controller/converter/UpdateUserPreferencesInputGraphQLDtoToUpdateUserPreferencesRequestConverter.java`:

```java
package com.wilton.playground.user.controller.converter;

import com.wilton.playground.user.controller.dto.UpdateUserPreferencesInputGraphQLDto;
import com.wilton.playground.user.service.dto.UpdateUserPreferencesRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;
import org.springframework.stereotype.Component;

@Component
public class UpdateUserPreferencesInputGraphQLDtoToUpdateUserPreferencesRequestConverter
        implements Converter<UpdateUserPreferencesInputGraphQLDto, UpdateUserPreferencesRequest> {

    @Override
    public @Nullable UpdateUserPreferencesRequest convert(
            UpdateUserPreferencesInputGraphQLDto source) {
        UpdateUserPreferencesRequest request = new UpdateUserPreferencesRequest();
        request.setMeasurementUnit(source.measurementUnit());
        request.setNotificationsEnabled(source.notificationsEnabled());
        request.setEmailDigestFrequency(source.emailDigestFrequency());
        request.setProfileVisibility(source.profileVisibility());
        request.setShowOnlineStatus(source.showOnlineStatus());
        request.setShowGameHistory(source.showGameHistory());
        request.setShowStatistics(source.showStatistics());
        request.setPreferredSports(source.preferredSports());
        return request;
    }
}
```

- [ ] **Step 6: Verify compilation**

Run: `./gradlew spotlessApply && ./gradlew classes`
Expected: BUILD SUCCESSFUL

- [ ] **Step 7: Commit**

```bash
git add src/main/java/com/wilton/playground/user/controller/dto/UserPreferencesGraphQLDto.java \
       src/main/java/com/wilton/playground/user/controller/dto/UpdateUserPreferencesInputGraphQLDto.java \
       src/main/java/com/wilton/playground/user/controller/dto/UpdateUserPreferencesResponseGraphQLDto.java \
       src/main/java/com/wilton/playground/user/controller/converter/UserPreferencesToUserPreferencesGraphQLDtoConverter.java \
       src/main/java/com/wilton/playground/user/controller/converter/UpdateUserPreferencesInputGraphQLDtoToUpdateUserPreferencesRequestConverter.java
git commit -m "feat(user-preferences): add GraphQL DTOs and converters (#79)"
```

---

## Task 7: GraphQL Controller

**Files:**
- Create: `src/main/java/com/wilton/playground/user/controller/UserPreferencesController.java`

**Note:** `CurrentUserGraphQLDto` does NOT need a `preferences` field. Spring GraphQL routes the `CurrentUser.preferences` field to the `@SchemaMapping` resolver method automatically — the DTO field would be dead code.

- [ ] **Step 1: Write failing controller test**

Create `src/test/java/com/wilton/playground/user/controller/UserPreferencesControllerGraphQlTest.java`. Includes tests for both the `@SchemaMapping` query and the mutation:

```java
package com.wilton.playground.user.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.core.SportType;
import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.user.domain.EmailDigestFrequency;
import com.wilton.playground.user.domain.MeasurementUnit;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.domain.ProfileVisibility;
import com.wilton.playground.user.domain.UserPreferences;
import com.wilton.playground.user.service.PlaygroundUserService;
import com.wilton.playground.user.service.UserPreferencesService;
import java.util.List;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.graphql.GraphQlTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest({UserPreferencesController.class, UserController.class})
class UserPreferencesControllerGraphQlTest extends AbstractGraphQlTest {

    @MockitoBean
    private UserPreferencesService userPreferencesService;

    @MockitoBean
    private PlaygroundUserService playgroundUserService;

    private UserPreferences createDefaultPreferences() {
        UserPreferences prefs = new UserPreferences();
        prefs.setId(1L);
        prefs.setMeasurementUnit(MeasurementUnit.METRIC);
        prefs.setNotificationsEnabled(true);
        prefs.setEmailDigestFrequency(EmailDigestFrequency.WEEKLY);
        prefs.setProfileVisibility(ProfileVisibility.PUBLIC);
        prefs.setShowOnlineStatus(true);
        prefs.setShowGameHistory(true);
        prefs.setShowStatistics(true);
        prefs.setPreferredSports(List.of());
        return prefs;
    }

    @Nested
    class Preferences {

        @Test
        void resolvesPreferencesOnCurrentUser() {
            var principal = createPrincipal("user-1");
            setAuthentication(principal);

            PlaygroundUser user = new PlaygroundUser();
            user.setId("user-1");
            user.setUsername("testuser");
            user.setFirstName("Test");
            user.setLastName("User");
            user.setDisplayName("Test User");
            when(playgroundUserService.getUserStrict(eq("user-1"), any())).thenReturn(user);
            when(userPreferencesService.getByUserId("user-1"))
                    .thenReturn(createDefaultPreferences());

            graphQlTester
                    .document(
                            """
                            query {
                                me {
                                    preferences {
                                        id
                                        measurementUnit
                                        notificationsEnabled
                                        emailDigestFrequency
                                        profileVisibility
                                        showOnlineStatus
                                        preferredSports
                                    }
                                }
                            }
                            """)
                    .execute()
                    .path("me.preferences.measurementUnit")
                    .entity(String.class)
                    .isEqualTo("METRIC")
                    .path("me.preferences.notificationsEnabled")
                    .entity(Boolean.class)
                    .isEqualTo(true)
                    .path("me.preferences.profileVisibility")
                    .entity(String.class)
                    .isEqualTo("PUBLIC")
                    .path("me.preferences.preferredSports")
                    .entityList(String.class)
                    .hasSize(0);
        }
    }

    @Nested
    class UpdateUserPreferences {

        @Test
        void updatesPreferences() {
            var principal = createPrincipal("user-1");
            setAuthentication(principal);

            UserPreferences updated = createDefaultPreferences();
            updated.setMeasurementUnit(MeasurementUnit.IMPERIAL);
            updated.setPreferredSports(List.of(SportType.BASKETBALL));

            when(userPreferencesService.updatePreferences(eq("user-1"), any()))
                    .thenReturn(updated);

            graphQlTester
                    .document(
                            """
                            mutation {
                                updateUserPreferences(input: {
                                    measurementUnit: IMPERIAL
                                    preferredSports: [BASKETBALL]
                                }) {
                                    ... on UpdateUserPreferencesResponse {
                                        preferences {
                                            id
                                            measurementUnit
                                            notificationsEnabled
                                            preferredSports
                                        }
                                    }
                                }
                            }
                            """)
                    .execute()
                    .path("updateUserPreferences.preferences.measurementUnit")
                    .entity(String.class)
                    .isEqualTo("IMPERIAL")
                    .path("updateUserPreferences.preferences.preferredSports[0]")
                    .entity(String.class)
                    .isEqualTo("BASKETBALL");
        }

        @Test
        void requiresAuthentication() {
            graphQlTester
                    .document(
                            """
                            mutation {
                                updateUserPreferences(input: { measurementUnit: IMPERIAL }) {
                                    ... on UpdateUserPreferencesResponse {
                                        preferences { id }
                                    }
                                }
                            }
                            """)
                    .execute()
                    .errors()
                    .expect(error -> error.getMessage().contains("Unauthorized"));
        }
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew test --tests "com.wilton.playground.user.controller.UserPreferencesControllerGraphQlTest"`
Expected: FAIL — `UserPreferencesController` does not exist

- [ ] **Step 3: Create UserPreferencesController**

Create `src/main/java/com/wilton/playground/user/controller/UserPreferencesController.java`. Follow `UserController.java` pattern — uses `@RestController`:

```java
package com.wilton.playground.user.controller;

import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.controller.dto.CurrentUserGraphQLDto;
import com.wilton.playground.user.controller.dto.UpdateUserPreferencesInputGraphQLDto;
import com.wilton.playground.user.controller.dto.UpdateUserPreferencesResponseGraphQLDto;
import com.wilton.playground.user.controller.dto.UserPreferencesGraphQLDto;
import com.wilton.playground.user.domain.UserPreferences;
import com.wilton.playground.user.service.UserPreferencesService;
import com.wilton.playground.user.service.dto.UpdateUserPreferencesRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class UserPreferencesController {

    private final UserPreferencesService userPreferencesService;
    private final ConversionService conversionService;

    @Autowired
    public UserPreferencesController(
            UserPreferencesService userPreferencesService,
            ConversionService conversionService) {
        this.userPreferencesService = userPreferencesService;
        this.conversionService = conversionService;
    }

    @PreAuthorize("isAuthenticated()")
    @SchemaMapping(typeName = "CurrentUser", field = "preferences")
    public UserPreferencesGraphQLDto preferences(
            CurrentUserGraphQLDto currentUser,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        UserPreferences preferences = userPreferencesService.getByUserId(principal.id());
        return conversionService.convert(preferences, UserPreferencesGraphQLDto.class);
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public UpdateUserPreferencesResponseGraphQLDto updateUserPreferences(
            @Argument UpdateUserPreferencesInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        UpdateUserPreferencesRequest request =
                conversionService.convert(input, UpdateUserPreferencesRequest.class);
        UserPreferences updated =
                userPreferencesService.updatePreferences(principal.id(), request);
        UserPreferencesGraphQLDto dto =
                conversionService.convert(updated, UserPreferencesGraphQLDto.class);
        return new UpdateUserPreferencesResponseGraphQLDto(dto);
    }
}
```

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew spotlessApply && ./gradlew test --tests "com.wilton.playground.user.controller.UserPreferencesControllerGraphQlTest"`
Expected: ALL PASS (adjust test as needed based on actual error message patterns from `AbstractGraphQlTest`)

- [ ] **Step 5: Commit**

```bash
git add src/main/java/com/wilton/playground/user/controller/UserPreferencesController.java \
       src/test/java/com/wilton/playground/user/controller/UserPreferencesControllerGraphQlTest.java
git commit -m "feat(user-preferences): add UserPreferencesController with GraphQL mutations and tests (#79)"
```

---

## Task 8: Cerbos Policy

**Files:**
- Create: `cerbos/policies/user_preferences.yaml`

- [ ] **Step 1: Create user_preferences Cerbos policy**

Create `cerbos/policies/user_preferences.yaml`. Self-owned resource — only the owner can read/update:

```yaml
---
apiVersion: api.cerbos.dev/v1
resourcePolicy:
  version: "default"
  resource: "user-preferences"
  rules:
    - actions:
        - read
        - update
      effect: EFFECT_ALLOW
      roles:
        - user
      condition:
        match:
          expr: request.resource.attr.ownerId == request.principal.id
```

- [ ] **Step 2: Commit**

```bash
git add cerbos/policies/user_preferences.yaml
git commit -m "feat(user-preferences): add Cerbos policy for self-owned preferences (#79)"
```

---

## Task 9: Repository Test

**Files:**
- Create: `src/test/java/com/wilton/playground/user/repository/UserPreferencesRepositoryTest.java`

- [ ] **Step 1: Write repository test**

Create `src/test/java/com/wilton/playground/user/repository/UserPreferencesRepositoryTest.java`. Follow `PlayerRepositoryTest.java` pattern:

```java
package com.wilton.playground.user.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.core.SportType;
import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.user.domain.EmailDigestFrequency;
import com.wilton.playground.user.domain.MeasurementUnit;
import com.wilton.playground.user.domain.ProfileVisibility;
import com.wilton.playground.user.domain.UserPreferences;
import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class UserPreferencesRepositoryTest extends AbstractDataJpaTest {

    @Autowired
    private UserPreferencesRepository userPreferencesRepository;

    @Autowired
    private EntityManager entityManager;

    private static final String USER_ID = "prefs-test-user";

    @BeforeEach
    void setUp() {
        entityManager
                .createNativeQuery(
                        "INSERT INTO playground_user (id, username, locale) VALUES (:id, :username, 'en')")
                .setParameter("id", USER_ID)
                .setParameter("username", "prefs-test")
                .executeUpdate();
        entityManager
                .createNativeQuery(
                        "INSERT INTO user_preferences (id, user_id) VALUES (nextval('user_preferences_seq'), :userId)")
                .setParameter("userId", USER_ID)
                .executeUpdate();
        entityManager.flush();
        entityManager.clear();
    }

    @Nested
    class FindByPlaygroundUserId {

        @Test
        void returnsPreferencesWhenExists() {
            Optional<UserPreferences> result =
                    userPreferencesRepository.findByPlaygroundUserId(USER_ID);

            assertThat(result).isPresent();
            assertThat(result.get().getMeasurementUnit()).isEqualTo(MeasurementUnit.METRIC);
            assertThat(result.get().getNotificationsEnabled()).isTrue();
            assertThat(result.get().getEmailDigestFrequency()).isEqualTo(EmailDigestFrequency.WEEKLY);
            assertThat(result.get().getProfileVisibility()).isEqualTo(ProfileVisibility.PUBLIC);
        }

        @Test
        void returnsEmptyWhenNotExists() {
            Optional<UserPreferences> result =
                    userPreferencesRepository.findByPlaygroundUserId("nonexistent");

            assertThat(result).isEmpty();
        }
    }

    @Nested
    class PreferredSports {

        @Test
        void savesAndLoadsPreferredSports() {
            UserPreferences prefs =
                    userPreferencesRepository.findByPlaygroundUserId(USER_ID).orElseThrow();
            prefs.setPreferredSports(List.of(SportType.BASKETBALL, SportType.TENNIS));
            userPreferencesRepository.save(prefs);
            entityManager.flush();
            entityManager.clear();

            UserPreferences reloaded =
                    userPreferencesRepository.findByPlaygroundUserId(USER_ID).orElseThrow();
            assertThat(reloaded.getPreferredSports())
                    .containsExactlyInAnyOrder(SportType.BASKETBALL, SportType.TENNIS);
        }
    }
}
```

- [ ] **Step 2: Run test**

Run: `./gradlew test --tests "com.wilton.playground.user.repository.UserPreferencesRepositoryTest"`
Expected: ALL PASS

- [ ] **Step 3: Commit**

```bash
git add src/test/java/com/wilton/playground/user/repository/UserPreferencesRepositoryTest.java
git commit -m "test(user-preferences): add UserPreferencesRepository tests (#79)"
```

---

## Task 10: Integration Test

**Files:**
- Create: `src/test/java/com/wilton/playground/integration/UserPreferencesIntegrationTest.java`

- [ ] **Step 1: Write integration test**

Create `src/test/java/com/wilton/playground/integration/UserPreferencesIntegrationTest.java`. Follow `GameIntegrationTest.java` pattern:

```java
package com.wilton.playground.integration;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class UserPreferencesIntegrationTest extends AbstractIntegrationTest {

    @Nested
    class PreferencesCreatedOnRegistration {

        @Test
        void queryPreferencesAfterProvisioningUser() {
            HttpGraphQlTester tester = authenticatedTester("integ-prefs-1", "prefs-user-1");
            provisionUser(tester);

            tester.document(
                            """
                            query {
                                me {
                                    preferences {
                                        id
                                        measurementUnit
                                        notificationsEnabled
                                        emailDigestFrequency
                                        profileVisibility
                                        showOnlineStatus
                                        showGameHistory
                                        showStatistics
                                        preferredSports
                                    }
                                }
                            }
                            """)
                    .execute()
                    .path("me.preferences.measurementUnit")
                    .entity(String.class)
                    .isEqualTo("METRIC")
                    .path("me.preferences.notificationsEnabled")
                    .entity(Boolean.class)
                    .isEqualTo(true)
                    .path("me.preferences.emailDigestFrequency")
                    .entity(String.class)
                    .isEqualTo("WEEKLY")
                    .path("me.preferences.profileVisibility")
                    .entity(String.class)
                    .isEqualTo("PUBLIC")
                    .path("me.preferences.preferredSports")
                    .entityList(String.class)
                    .hasSize(0);
        }
    }

    @Nested
    class UpdatePreferences {

        @Test
        void partialUpdateChangesOnlySpecifiedFields() {
            HttpGraphQlTester tester = authenticatedTester("integ-prefs-2", "prefs-user-2");
            provisionUser(tester);

            tester.document(
                            """
                            mutation {
                                updateUserPreferences(input: {
                                    measurementUnit: IMPERIAL
                                    preferredSports: [BASKETBALL, TENNIS]
                                }) {
                                    ... on UpdateUserPreferencesResponse {
                                        preferences {
                                            measurementUnit
                                            notificationsEnabled
                                            emailDigestFrequency
                                            preferredSports
                                        }
                                    }
                                }
                            }
                            """)
                    .execute()
                    .path("updateUserPreferences.preferences.measurementUnit")
                    .entity(String.class)
                    .isEqualTo("IMPERIAL")
                    .path("updateUserPreferences.preferences.notificationsEnabled")
                    .entity(Boolean.class)
                    .isEqualTo(true) // unchanged — was not in input
                    .path("updateUserPreferences.preferences.emailDigestFrequency")
                    .entity(String.class)
                    .isEqualTo("WEEKLY") // unchanged
                    .path("updateUserPreferences.preferences.preferredSports")
                    .entityList(String.class)
                    .containsExactly("BASKETBALL", "TENNIS");
        }
    }
}
```

- [ ] **Step 2: Run integration test**

Run: `./gradlew test --tests "com.wilton.playground.integration.UserPreferencesIntegrationTest"`
Expected: ALL PASS

- [ ] **Step 3: Commit**

```bash
git add src/test/java/com/wilton/playground/integration/UserPreferencesIntegrationTest.java
git commit -m "test(user-preferences): add integration tests for preferences lifecycle (#79)"
```

---

## Task 11: Top-Level Profile Visibility Enforcement

**Files:**
- Modify: `src/main/java/com/wilton/playground/user/controller/UserController.java`

This task adds top-level profile visibility enforcement in the `user` query resolver. When a viewer queries another user's profile, the resolver checks the target user's `profileVisibility` setting:
- `PUBLIC` → return the user normally
- `FRIENDS_ONLY` → return the user only if the viewer follows them
- `PRIVATE` → return the user only if the viewer is the user themselves

- [ ] **Step 1: Write failing integration test for profile visibility**

Add to `src/test/java/com/wilton/playground/integration/UserPreferencesIntegrationTest.java`:

```java
    @Nested
    class ProfileVisibility {

        @Test
        void privateUserNotVisibleToOtherUsers() {
            // Create target user and set visibility to PRIVATE
            HttpGraphQlTester targetTester = authenticatedTester("integ-prefs-private", "prefs-private");
            provisionUser(targetTester);
            targetTester.document(
                    """
                    mutation {
                        updateUserPreferences(input: { profileVisibility: PRIVATE }) {
                            ... on UpdateUserPreferencesResponse {
                                preferences { profileVisibility }
                            }
                        }
                    }
                    """)
                    .execute()
                    .path("updateUserPreferences.preferences.profileVisibility")
                    .entity(String.class)
                    .isEqualTo("PRIVATE");

            // Query as a different user — should get null
            HttpGraphQlTester viewerTester = authenticatedTester("integ-prefs-viewer", "prefs-viewer");
            provisionUser(viewerTester);
            viewerTester.document(
                    """
                    query {
                        user(input: { username: "prefs-private" }) {
                            id
                            username
                        }
                    }
                    """)
                    .execute()
                    .path("user")
                    .valueIsNull();
        }

        @Test
        void publicUserVisibleToEveryone() {
            HttpGraphQlTester targetTester = authenticatedTester("integ-prefs-public", "prefs-public");
            provisionUser(targetTester);

            HttpGraphQlTester viewerTester = authenticatedTester("integ-prefs-viewer2", "prefs-viewer2");
            provisionUser(viewerTester);
            viewerTester.document(
                    """
                    query {
                        user(input: { username: "prefs-public" }) {
                            id
                            username
                        }
                    }
                    """)
                    .execute()
                    .path("user.username")
                    .entity(String.class)
                    .isEqualTo("prefs-public");
        }
    }
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew test --tests "com.wilton.playground.integration.UserPreferencesIntegrationTest.ProfileVisibility"`
Expected: FAIL — `privateUserNotVisibleToOtherUsers` returns the user instead of null

- [ ] **Step 3: Add visibility check to UserController.user()**

In `src/main/java/com/wilton/playground/user/controller/UserController.java`:

1. Inject `UserPreferencesService` and `FollowRepository` (or `FollowService`) into the constructor.

2. In the `user()` query method, after fetching the user and the blocked-user check, add the visibility check:

```java
    // After: if (blockedUserContext != null && blockedUserContext.isBlocked(user.getId())) { return null; }
    // Add profile visibility enforcement:
    if (principal == null || !principal.id().equals(user.getId())) {
        UserPreferences prefs = userPreferencesService.getByUserId(user.getId());
        if (prefs.getProfileVisibility() == ProfileVisibility.PRIVATE) {
            return null;
        }
        if (prefs.getProfileVisibility() == ProfileVisibility.FRIENDS_ONLY) {
            if (principal == null || !followRepository.existsByFollowerIdAndFollowingId(principal.id(), user.getId())) {
                return null;
            }
        }
    }
```

Check the exact `FollowRepository` method signature — it may be `existsByFollower_IdAndFollowed_Id` or similar. Use the derived query method that already exists, or add one.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew spotlessApply && ./gradlew test --tests "com.wilton.playground.integration.UserPreferencesIntegrationTest"`
Expected: ALL PASS

- [ ] **Step 5: Commit**

```bash
git add src/main/java/com/wilton/playground/user/controller/UserController.java \
       src/test/java/com/wilton/playground/integration/UserPreferencesIntegrationTest.java
git commit -m "feat(user-preferences): add top-level profile visibility enforcement in user query (#79)"
```

---

## Task 12: Full Test Suite Verification

- [ ] **Step 1: Run format check**

Run: `./gradlew spotlessApply`
Expected: BUILD SUCCESSFUL

- [ ] **Step 2: Run full test suite**

Run: `./gradlew test`
Expected: ALL TESTS PASS — no regressions in existing tests

- [ ] **Step 3: Final commit (if spotless made changes)**

```bash
git add -A
git commit -m "style: apply spotless formatting (#79)"
```

Only commit if there are actual changes from spotless.
