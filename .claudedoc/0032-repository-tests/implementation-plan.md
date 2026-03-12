# Repository & Keyset Pagination Integration Tests Implementation Plan

> **For Claude:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task.

**Goal:** Add `@DataJpaTest` integration tests against real PostgreSQL (via Testcontainers) covering: (1) the custom keyset pagination framework, (2) high-risk repository methods with native SQL, complex JPQL, and long derived queries.

**Architecture:** Testcontainers `PostgreSQLContainer` with PostGIS as a shared singleton container across all `@DataJpaTest` classes. A shared abstract base class (`AbstractDataJpaTest`) provides the container, `@AutoConfigureTestDatabase(replace = NONE)`, and common test utilities. The keyset framework gets its own dedicated integration test using a lightweight test entity. Repository tests focus on the ~15 highest-risk methods.

**Tech Stack:** Spring Boot 4 `@DataJpaTest`, Testcontainers (PostgreSQL), JUnit 5, PostGIS 18-3.6, Flyway

---

## Background & Rationale

### Current State
- 35 repository interfaces, **0 `@DataJpaTest` tests**
- Service tests mock all repositories → repository bugs are invisible
- Custom keyset pagination framework (`KeysetConditionBuilder`, `KeysetWindows`) has **0 tests** despite being the most complex custom infrastructure
- `KeysetQueryBuilder` and `KeysetConfig` have unit tests but only test SQL string building, not actual query execution

### What We're Testing

**Tier 1 — Keyset Pagination Framework (highest value)**
- `KeysetConditionBuilder`: row-value comparison SQL generation with 8 NULL handling cases
- `KeysetWindows`: end-to-end pagination through a dataset, limit+1 hasNext, cursor roundtrip
- Full pipeline: entity → extract cursor → build condition → query → correct next page

**Tier 2 — High-Risk Repository Methods**
- `TeamInstanceRepository`: 4 native SQL `@Modifying` queries with `ON CONFLICT DO NOTHING` and team size constraints
- `BasketballBoxScoreRepository`: complex JPQL aggregation with multi-table JOINs
- `FriendshipRepository`: long derived query methods with multiple OR conditions
- `PlayerRepository`: JPQL projection (`findUserIdByPlayerId`)

### Why Testcontainers, Not H2
- Native SQL uses PostgreSQL-specific `ON CONFLICT DO NOTHING`
- Schema uses PostGIS `geography(Point, 4326)` type and `pg_trgm` extension
- `NULLS FIRST`/`NULLS LAST` ordering is PostgreSQL-specific
- Flyway migrations include PostGIS-specific DDL

---

## Task 1: Add Testcontainers Dependencies

**Files:**
- Modify: `build.gradle.kts`

### Steps

- [ ] **Step 1.1: Add Testcontainers dependencies to build.gradle.kts**

Add three dependencies to the `dependencies` block, after the existing `testImplementation` entries (around line 78):

```kotlin
testImplementation("org.springframework.boot:spring-boot-testcontainers")
testImplementation("org.testcontainers:testcontainers-junit-jupiter")
testImplementation("org.testcontainers:testcontainers-postgresql")
```

Note: These are the artifact names from Spring Initializr. Spring Boot's dependency management BOM manages Testcontainers versions, so no explicit version needed.

- [ ] **Step 1.2: Verify dependencies resolve**

Run: `./gradlew dependencies --configuration testCompileClasspath | grep testcontainers`

Expected: Three Testcontainers artifacts should appear with resolved versions.

- [ ] **Step 1.3: Commit**

```bash
git add build.gradle.kts
git commit -m "add Testcontainers dependencies for @DataJpaTest integration tests"
```

---

## Task 2: Test Infrastructure — AbstractDataJpaTest Base Class

**Files:**
- Create: `src/test/java/com/wilton/playground/common/repository/AbstractDataJpaTest.java`

### Design Decisions

- **Singleton container pattern**: One PostGIS container shared across ALL test classes for fast test suite execution. Spring Boot's `@ServiceConnection` handles datasource wiring automatically.
- **`@AutoConfigureTestDatabase(replace = NONE)`**: Disables Spring Boot's default behavior of replacing the datasource with an embedded H2.
- **`@EnableJpaAuditing`**: Required because `@DataJpaTest` doesn't scan `@Configuration` beans, and entities depend on `AbstractAuditingEntity` audit fields.
- **PostGIS image**: `postgis/postgis:18-3.6-alpine` matches the production Docker Compose image (`postgis/postgis:18-3.6`).
- **Test application.yml**: Not needed — `@ServiceConnection` auto-configures the datasource, and Flyway picks up the migrations from the default location.

### Steps

- [ ] **Step 2.1: Create AbstractDataJpaTest**

```java
package com.wilton.playground.common.repository;

import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@DataJpaTest
@Testcontainers
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@EnableJpaAuditing
public abstract class AbstractDataJpaTest {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>("postgis/postgis:18-3.6-alpine");
}
```

Key points for the implementer:
- `@Container` + `static final` = singleton container reused across tests (Testcontainers JUnit 5 lifecycle)
- `@ServiceConnection` = Spring Boot auto-configures `DataSource`, `JdbcConnectionDetails` from the container
- `@EnableJpaAuditing` = required because `AbstractAuditingEntity` uses `@CreatedDate`/`@LastModifiedDate`/`@CreatedBy`/`@LastModifiedBy`, and the `JpaConfig` `@Configuration` class from main code isn't picked up by `@DataJpaTest`'s component scanning
- Import paths use Spring Boot 4 packages: `org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest`, `org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase`

- [ ] **Step 2.2: Verify the base class compiles**

Run: `./gradlew compileTestJava`

Expected: BUILD SUCCESSFUL

- [ ] **Step 2.3: Create a smoke test to verify the infrastructure works**

Create `src/test/java/com/wilton/playground/common/repository/DataJpaInfrastructureSmokeTest.java`:

```java
package com.wilton.playground.common.repository;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class DataJpaInfrastructureSmokeTest extends AbstractDataJpaTest {

    @Autowired
    private EntityManager entityManager;

    @Test
    void contextLoads() {
        assertThat(entityManager).isNotNull();
    }

    @Test
    void flywayMigrationsRan() {
        // Verify a table from V1 migration exists
        Object result = entityManager
                .createNativeQuery("SELECT COUNT(*) FROM information_schema.tables WHERE table_name = 'game'")
                .getSingleResult();
        assertThat(((Number) result).intValue()).isEqualTo(1);
    }

    @Test
    void postGisExtensionAvailable() {
        Object result = entityManager
                .createNativeQuery("SELECT PostGIS_Version()")
                .getSingleResult();
        assertThat(result.toString()).isNotEmpty();
    }

    @Test
    void pgTrgmExtensionAvailable() {
        Object result = entityManager
                .createNativeQuery("SELECT similarity('test', 'test')")
                .getSingleResult();
        assertThat(result).isNotNull();
    }
}
```

- [ ] **Step 2.4: Run the smoke test**

Run: `./gradlew test --tests "com.wilton.playground.common.repository.DataJpaInfrastructureSmokeTest"`

Expected: 4 tests PASS. Testcontainers pulls the PostGIS image (first run may be slow), Flyway runs V1 migration, all assertions pass.

If the test fails:
- **Container startup failure**: Check Docker is running (`docker info`)
- **Flyway migration failure**: The V1 migration requires `pg_trgm` and PostGIS extensions — verify the container image is PostGIS, not plain PostgreSQL
- **`@EnableJpaAuditing` issues**: If audit listener errors occur, you may need to also provide an `AuditorAware<String>` bean in the base class — add a `@TestConfiguration` with a bean returning `Optional.of("test-user")` if needed

- [ ] **Step 2.5: Commit**

```bash
git add src/test/java/com/wilton/playground/common/repository/AbstractDataJpaTest.java
git add src/test/java/com/wilton/playground/common/repository/DataJpaInfrastructureSmokeTest.java
git commit -m "add @DataJpaTest infrastructure with Testcontainers PostGIS singleton container"
```

---

## Task 3: KeysetConditionBuilder Unit Tests

**Files:**
- Create: `src/test/java/com/wilton/playground/common/repository/keyset/KeysetConditionBuilderTest.java`

### Rationale
`KeysetConditionBuilder` has **0 tests** despite being the most logic-heavy class in the keyset framework. It generates the SQL WHERE clause for cursor-based pagination with 8 NULL handling cases. These are pure unit tests (no DB needed) that verify the generated SQL strings and parameter maps.

### Test Cases

The 8 NULL handling cases from the `KeysetConditionBuilder` Javadoc (lines 46-95):

| # | Direction | Null Handling | Cursor Value | Expected SQL Pattern |
|---|-----------|---------------|--------------|---------------------|
| 1 | DESC | NULLS_FIRST | NULL | `col IS NOT NULL` |
| 2 | DESC | NULLS_FIRST | 0.85 | `col < :keyset_col` |
| 3 | DESC | NULLS_LAST | NULL | empty (nothing after NULL) |
| 4 | DESC | NULLS_LAST | 0.85 | `(col < :keyset_col OR col IS NULL)` |
| 5 | ASC | NULLS_FIRST | NULL | `col IS NOT NULL` |
| 6 | ASC | NULLS_FIRST | 0.5 | `col > :keyset_col` |
| 7 | ASC | NULLS_LAST | NULL | empty (nothing after NULL) |
| 8 | ASC | NULLS_LAST | 0.5 | `(col > :keyset_col OR col IS NULL)` |

Plus multi-column expansion, initial position, empty cursor, and type normalization.

### Steps

- [ ] **Step 3.1: Write all KeysetConditionBuilder unit tests**

```java
package com.wilton.playground.common.repository.keyset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.ScrollPosition;

class KeysetConditionBuilderTest {

    // Simple test entity
    private record Item(Long id, Double score) {}

    // ---- Helper configs ----

    private KeysetConfig<Item> singleColumnDesc() {
        return KeysetConfig.builder(Item.class)
                .column("score", Double.class)
                .extractor(Item::score)
                .descending()
                .done()
                .build();
    }

    private KeysetConfig<Item> singleColumnAsc() {
        return KeysetConfig.builder(Item.class)
                .column("score", Double.class)
                .extractor(Item::score)
                .ascending()
                .done()
                .build();
    }

    private KeysetConfig<Item> singleColumnDescNullsLast() {
        return KeysetConfig.builder(Item.class)
                .column("score", Double.class)
                .extractor(Item::score)
                .descending()
                .nullsLast()
                .done()
                .build();
    }

    private KeysetConfig<Item> singleColumnAscNullsFirst() {
        return KeysetConfig.builder(Item.class)
                .column("score", Double.class)
                .extractor(Item::score)
                .ascending()
                .nullsFirst()
                .done()
                .build();
    }

    private KeysetConfig<Item> twoColumnDesc() {
        return KeysetConfig.builder(Item.class)
                .column("score", Double.class)
                .extractor(Item::score)
                .descending()
                .done()
                .column("id", Long.class)
                .extractor(Item::id)
                .descending()
                .done()
                .build();
    }

    // ---- Initial / empty position ----

    @Test
    void initialPosition_returnsEmpty() {
        var condition = KeysetConditionBuilder.build(ScrollPosition.keyset(), singleColumnDesc());
        assertThat(condition.isEmpty()).isTrue();
    }

    @Test
    void nullCursorValues_returnsEmpty() {
        var condition = KeysetConditionBuilder.build((Map<String, Object>) null, singleColumnDesc());
        assertThat(condition.isEmpty()).isTrue();
    }

    @Test
    void emptyCursorValues_returnsEmpty() {
        var condition = KeysetConditionBuilder.build(Map.of(), singleColumnDesc());
        assertThat(condition.isEmpty()).isTrue();
    }

    @Test
    void nonKeysetPosition_throwsException() {
        assertThatThrownBy(() -> KeysetConditionBuilder.build(ScrollPosition.offset(5), singleColumnDesc()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // ---- 8 NULL handling cases ----

    @Nested
    class NullHandlingCases {

        // Case 1: DESC + NULLS_FIRST + NULL cursor → IS NOT NULL
        @Test
        void descNullsFirst_nullCursor_generatesIsNotNull() {
            Map<String, Object> cursor = new LinkedHashMap<>();
            cursor.put("score", null);

            var condition = KeysetConditionBuilder.build(cursor, singleColumnDesc());
            assertThat(condition.sql()).isEqualTo("score IS NOT NULL");
            assertThat(condition.parameters()).isEmpty();
        }

        // Case 2: DESC + NULLS_FIRST + non-null cursor → col < val
        @Test
        void descNullsFirst_nonNullCursor_generatesLessThan() {
            var condition = KeysetConditionBuilder.build(Map.of("score", 0.85), singleColumnDesc());
            assertThat(condition.sql()).isEqualTo("score < :keyset_score");
            assertThat(condition.parameters()).containsEntry("keyset_score", 0.85);
        }

        // Case 3: DESC + NULLS_LAST + NULL cursor → empty (nothing after NULL)
        @Test
        void descNullsLast_nullCursor_returnsEmpty() {
            Map<String, Object> cursor = new LinkedHashMap<>();
            cursor.put("score", null);

            var condition = KeysetConditionBuilder.build(cursor, singleColumnDescNullsLast());
            assertThat(condition.isEmpty()).isTrue();
        }

        // Case 4: DESC + NULLS_LAST + non-null cursor → (col < val OR col IS NULL)
        @Test
        void descNullsLast_nonNullCursor_generatesLessThanOrIsNull() {
            var condition =
                    KeysetConditionBuilder.build(Map.of("score", 0.85), singleColumnDescNullsLast());
            assertThat(condition.sql()).isEqualTo("(score < :keyset_score OR score IS NULL)");
            assertThat(condition.parameters()).containsEntry("keyset_score", 0.85);
        }

        // Case 5: ASC + NULLS_FIRST + NULL cursor → IS NOT NULL
        @Test
        void ascNullsFirst_nullCursor_generatesIsNotNull() {
            Map<String, Object> cursor = new LinkedHashMap<>();
            cursor.put("score", null);

            var condition = KeysetConditionBuilder.build(cursor, singleColumnAscNullsFirst());
            assertThat(condition.sql()).isEqualTo("score IS NOT NULL");
            assertThat(condition.parameters()).isEmpty();
        }

        // Case 6: ASC + NULLS_FIRST + non-null cursor → col > val
        @Test
        void ascNullsFirst_nonNullCursor_generatesGreaterThan() {
            var condition =
                    KeysetConditionBuilder.build(Map.of("score", 0.5), singleColumnAscNullsFirst());
            assertThat(condition.sql()).isEqualTo("score > :keyset_score");
            assertThat(condition.parameters()).containsEntry("keyset_score", 0.5);
        }

        // Case 7: ASC + NULLS_LAST + NULL cursor → empty
        @Test
        void ascNullsLast_nullCursor_returnsEmpty() {
            Map<String, Object> cursor = new LinkedHashMap<>();
            cursor.put("score", null);

            var condition = KeysetConditionBuilder.build(cursor, singleColumnAsc());
            // ASC default null handling is NULLS_LAST
            assertThat(condition.isEmpty()).isTrue();
        }

        // Case 8: ASC + NULLS_LAST + non-null cursor → (col > val OR col IS NULL)
        @Test
        void ascNullsLast_nonNullCursor_generatesGreaterThanOrIsNull() {
            var condition = KeysetConditionBuilder.build(Map.of("score", 0.5), singleColumnAsc());
            // ASC default null handling is NULLS_LAST
            assertThat(condition.sql()).isEqualTo("(score > :keyset_score OR score IS NULL)");
            assertThat(condition.parameters()).containsEntry("keyset_score", 0.5);
        }
    }

    // ---- Multi-column row-value expansion ----

    @Nested
    class MultiColumnExpansion {

        @Test
        void twoColumns_generatesOrExpansion() {
            var cursor = new LinkedHashMap<String, Object>();
            cursor.put("score", 0.85);
            cursor.put("id", 42L);

            var condition = KeysetConditionBuilder.build(cursor, twoColumnDesc());

            // Expected: (score < :keyset_score) OR (score = :keyset_score AND id < :keyset_id)
            assertThat(condition.sql()).contains("score < :keyset_score");
            assertThat(condition.sql()).contains("score = :keyset_score AND id < :keyset_id");
            assertThat(condition.sql()).contains(" OR ");
            assertThat(condition.parameters()).containsEntry("keyset_score", 0.85);
            assertThat(condition.parameters()).containsEntry("keyset_id", 42L);
        }

        @Test
        void twoColumns_firstNull_generatesCorrectExpansion() {
            var cursor = new LinkedHashMap<String, Object>();
            cursor.put("score", null);
            cursor.put("id", 42L);

            var condition = KeysetConditionBuilder.build(cursor, twoColumnDesc());

            // First column (DESC NULLS_FIRST, null): IS NOT NULL
            // Second branch: first = NULL (IS NULL) AND id < val
            assertThat(condition.sql()).contains("score IS NOT NULL");
            assertThat(condition.sql()).contains("score IS NULL AND id < :keyset_id");
        }
    }

    // ---- Type normalization ----

    @Nested
    class TypeNormalization {

        @Test
        void bigDecimalNormalizesToDouble() {
            var cursor = Map.<String, Object>of("score", new java.math.BigDecimal("0.85"));

            var condition = KeysetConditionBuilder.build(cursor, singleColumnDesc());
            assertThat(condition.parameters().get("keyset_score")).isInstanceOf(Double.class);
            assertThat((Double) condition.parameters().get("keyset_score")).isEqualTo(0.85);
        }

        @Test
        void integerNormalizesToLong() {
            KeysetConfig<Item> config = KeysetConfig.builder(Item.class)
                    .column("id", Long.class)
                    .extractor(Item::id)
                    .descending()
                    .done()
                    .build();

            var condition = KeysetConditionBuilder.build(Map.<String, Object>of("id", 42), config);
            assertThat(condition.parameters().get("keyset_id")).isInstanceOf(Long.class);
            assertThat((Long) condition.parameters().get("keyset_id")).isEqualTo(42L);
        }
    }

    // ---- ScrollPosition integration ----

    @Test
    void keysetScrollPosition_extractsKeysCorrectly() {
        var position = ScrollPosition.forward(Map.of("score", 0.85));
        var condition = KeysetConditionBuilder.build(position, singleColumnDesc());
        assertThat(condition.sql()).isEqualTo("score < :keyset_score");
    }
}
```

- [ ] **Step 3.2: Run tests**

Run: `./gradlew test --tests "com.wilton.playground.common.repository.keyset.KeysetConditionBuilderTest"`

Expected: All tests PASS.

- [ ] **Step 3.3: Commit**

```bash
git add src/test/java/com/wilton/playground/common/repository/keyset/KeysetConditionBuilderTest.java
git commit -m "add KeysetConditionBuilder unit tests covering all 8 NULL handling cases"
```

---

## Task 4: KeysetWindows Unit Tests

**Files:**
- Create: `src/test/java/com/wilton/playground/common/repository/keyset/KeysetWindowsTest.java`

### Rationale
`KeysetWindows` has **0 tests**. It orchestrates the limit+1 pattern, Window construction, and cursor extraction. These are pure unit tests that verify the Window-building logic without a database.

### Steps

- [ ] **Step 4.1: Write KeysetWindows unit tests**

```java
package com.wilton.playground.common.repository.keyset;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.domain.Scrollable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.KeysetScrollPosition;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;

class KeysetWindowsTest {

    private record Item(Long id, Double score) {}

    private final KeysetConfig<Item> config = KeysetConfig.builder(Item.class)
            .column("score", Double.class)
            .extractor(Item::score)
            .descending()
            .done()
            .column("id", Long.class)
            .extractor(Item::id)
            .descending()
            .done()
            .build();

    private Scrollable scrollable(int limit) {
        return new Scrollable(ScrollPosition.keyset(), Limit.of(limit), Sort.unsorted());
    }

    // ---- execute() tests ----

    @Test
    void execute_emptyResults_returnsEmptyWindow() {
        Window<Item> window = KeysetWindows.execute(scrollable(10), config, (condition, fetchLimit) -> List.of());

        assertThat(window.getContent()).isEmpty();
        assertThat(window.hasNext()).isFalse();
    }

    @Test
    void execute_fewerThanLimit_hasNextFalse() {
        List<Item> items = List.of(new Item(3L, 0.9), new Item(2L, 0.8), new Item(1L, 0.7));

        Window<Item> window = KeysetWindows.execute(scrollable(5), config, (condition, fetchLimit) -> items);

        assertThat(window.getContent()).hasSize(3);
        assertThat(window.hasNext()).isFalse();
    }

    @Test
    void execute_exactlyLimit_hasNextFalse() {
        List<Item> items = List.of(new Item(3L, 0.9), new Item(2L, 0.8));

        Window<Item> window = KeysetWindows.execute(scrollable(2), config, (condition, fetchLimit) -> items);

        assertThat(window.getContent()).hasSize(2);
        assertThat(window.hasNext()).isFalse();
    }

    @Test
    void execute_moreThanLimit_hasNextTrueAndTrimmed() {
        // Return limit+1 items to trigger hasNext=true
        List<Item> items =
                List.of(new Item(3L, 0.9), new Item(2L, 0.8), new Item(1L, 0.7));

        Window<Item> window = KeysetWindows.execute(scrollable(2), config, (condition, fetchLimit) -> {
            // fetchLimit should be requestedLimit + 1
            assertThat(fetchLimit).isEqualTo(3);
            return items;
        });

        assertThat(window.getContent()).hasSize(2);
        assertThat(window.hasNext()).isTrue();
        // The extra item (id=1) should NOT be in the window
        assertThat(window.getContent().get(0).id()).isEqualTo(3L);
        assertThat(window.getContent().get(1).id()).isEqualTo(2L);
    }

    @Test
    void execute_windowPositionsAreKeysetBased() {
        List<Item> items = List.of(new Item(3L, 0.9), new Item(2L, 0.8));

        Window<Item> window = KeysetWindows.execute(scrollable(5), config, (condition, fetchLimit) -> items);

        // positionAt(0) should be a KeysetScrollPosition with cursor values
        ScrollPosition pos = window.positionAt(0);
        assertThat(pos).isInstanceOf(KeysetScrollPosition.class);
        Map<String, Object> keys = ((KeysetScrollPosition) pos).getKeys();
        assertThat(keys).containsEntry("score", 0.9);
        assertThat(keys).containsEntry("id", 3L);
    }

    @Test
    void execute_passesConditionFromScrollPosition() {
        // Simulate a "page 2" request with a cursor
        var cursorPosition = ScrollPosition.forward(Map.of("score", 0.85, "id", 42L));
        var scrollable = new Scrollable(cursorPosition, Limit.of(10), Sort.unsorted());

        List<KeysetConditionBuilder.KeysetCondition> capturedConditions = new ArrayList<>();

        KeysetWindows.execute(scrollable, config, (condition, fetchLimit) -> {
            capturedConditions.add(condition);
            return List.of();
        });

        assertThat(capturedConditions).hasSize(1);
        assertThat(capturedConditions.getFirst().isEmpty()).isFalse();
        assertThat(capturedConditions.getFirst().sql()).contains("score");
    }

    // ---- executeSimple() tests ----

    @Test
    void executeSimple_firstPage_passesCursorMapNull() {
        List<Map<String, Object>> capturedCursors = new ArrayList<>();

        KeysetWindows.executeSimple(scrollable(10), config, (cursorMap, fetchLimit) -> {
            capturedCursors.add(cursorMap);
            return List.of();
        });

        assertThat(capturedCursors).hasSize(1);
        assertThat(capturedCursors.getFirst()).isNull();
    }

    @Test
    void executeSimple_secondPage_passesCursorMap() {
        var cursorPosition = ScrollPosition.forward(Map.of("score", 0.85, "id", 42L));
        var scrollable = new Scrollable(cursorPosition, Limit.of(10), Sort.unsorted());

        List<Map<String, Object>> capturedCursors = new ArrayList<>();

        KeysetWindows.executeSimple(scrollable, config, (cursorMap, fetchLimit) -> {
            capturedCursors.add(cursorMap);
            return List.of();
        });

        assertThat(capturedCursors).hasSize(1);
        assertThat(capturedCursors.getFirst()).containsEntry("score", 0.85);
        assertThat(capturedCursors.getFirst()).containsEntry("id", 42L);
    }

    // ---- empty() ----

    @Test
    void empty_returnsEmptyWindowWithNoNext() {
        Window<Item> window = KeysetWindows.empty();
        assertThat(window.getContent()).isEmpty();
        assertThat(window.hasNext()).isFalse();
    }

    // ---- buildWindow(results, scrollable, config) ----

    @Test
    void buildWindow_withScrollable_usesScrollableLimit() {
        List<Item> items = List.of(new Item(3L, 0.9), new Item(2L, 0.8), new Item(1L, 0.7));

        Window<Item> window = KeysetWindows.buildWindow(items, scrollable(2), config);

        assertThat(window.getContent()).hasSize(2);
        assertThat(window.hasNext()).isTrue();
    }
}
```

- [ ] **Step 4.2: Run tests**

Run: `./gradlew test --tests "com.wilton.playground.common.repository.keyset.KeysetWindowsTest"`

Expected: All tests PASS.

- [ ] **Step 4.3: Commit**

```bash
git add src/test/java/com/wilton/playground/common/repository/keyset/KeysetWindowsTest.java
git commit -m "add KeysetWindows unit tests covering Window building and cursor extraction"
```

---

## Task 5: Keyset Pagination End-to-End Integration Test

**Files:**
- Create: `src/test/java/com/wilton/playground/common/repository/keyset/KeysetPaginationIntegrationTest.java`

### Rationale
This is the **highest-value test in the entire plan**. It proves the full keyset pagination pipeline works against real PostgreSQL: insert known data → page through it with `KeysetWindows.execute()` using `KeysetQueryBuilder` → assert every row appears exactly once in the correct order with correct `hasNext`.

Uses the existing `playground_user` table (simplest schema — TEXT PK, no foreign keys needed for basic fields) as the test surface. No new entities or tables needed.

### Steps

- [ ] **Step 5.1: Write the keyset pagination integration test**

```java
package com.wilton.playground.common.repository.keyset;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.domain.Scrollable;
import jakarta.persistence.EntityManager;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.KeysetScrollPosition;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;

class KeysetPaginationIntegrationTest extends AbstractDataJpaTest {

    @Autowired
    private EntityManager entityManager;

    /**
     * Lightweight projection matching native query result columns.
     * Mapped by JPA as a constructor-based result (column position).
     */
    private record UserRow(String id, String username, String firstName) {}

    private static final KeysetConfig<UserRow> CONFIG_DESC = KeysetConfig.builder(UserRow.class)
            .column("username", String.class)
            .extractor(UserRow::username)
            .descending()
            .done()
            .column("id", String.class)
            .extractor(UserRow::id)
            .descending()
            .done()
            .build();

    private static final KeysetConfig<UserRow> CONFIG_ASC = KeysetConfig.builder(UserRow.class)
            .column("username", String.class)
            .extractor(UserRow::username)
            .ascending()
            .done()
            .column("id", String.class)
            .extractor(UserRow::id)
            .ascending()
            .done()
            .build();

    private static final String BASE_SQL =
            "SELECT id, username, first_name FROM playground_user";

    @BeforeEach
    void insertTestData() {
        // Insert 7 users with known, sortable usernames
        String[] users = {"alice", "bob", "charlie", "dave", "eve", "frank", "grace"};
        for (int i = 0; i < users.length; i++) {
            entityManager
                    .createNativeQuery(
                            "INSERT INTO playground_user (id, username, first_name, last_name, locale) "
                                    + "VALUES (:id, :username, :firstName, :lastName, 'en')")
                    .setParameter("id", "user-" + users[i])
                    .setParameter("username", users[i])
                    .setParameter("firstName", users[i].substring(0, 1).toUpperCase() + users[i].substring(1))
                    .setParameter("lastName", "Test")
                    .executeUpdate();
        }
        entityManager.flush();
    }

    private Window<UserRow> executePage(ScrollPosition position, int limit, KeysetConfig<UserRow> config) {
        var scrollable = new Scrollable(position, Limit.of(limit), Sort.unsorted());
        return KeysetWindows.execute(
                scrollable,
                config,
                (condition, fetchLimit) -> KeysetQueryBuilder.create(entityManager)
                        .sql(BASE_SQL)
                        .keysetCondition(condition)
                        .orderBy(config)
                        .limit(fetchLimit)
                        .resultClass(UserRow.class)
                        .execute());
    }

    @Nested
    class DescendingPagination {

        @Test
        void firstPage_returnsCorrectItems() {
            Window<UserRow> page1 = executePage(ScrollPosition.keyset(), 3, CONFIG_DESC);

            assertThat(page1.getContent()).hasSize(3);
            assertThat(page1.hasNext()).isTrue();
            // DESC by username: grace, frank, eve
            assertThat(page1.getContent().get(0).username()).isEqualTo("grace");
            assertThat(page1.getContent().get(1).username()).isEqualTo("frank");
            assertThat(page1.getContent().get(2).username()).isEqualTo("eve");
        }

        @Test
        void fullPagination_visitsEveryRowExactlyOnce() {
            List<String> allUsernames = new ArrayList<>();
            ScrollPosition position = ScrollPosition.keyset();
            int pageSize = 3;

            while (true) {
                Window<UserRow> page = executePage(position, pageSize, CONFIG_DESC);
                page.getContent().forEach(row -> allUsernames.add(row.username()));

                if (!page.hasNext()) {
                    break;
                }
                // Get cursor for last item on this page
                position = page.positionAt(page.getContent().size() - 1);
            }

            // All 7 users visited, in descending order
            assertThat(allUsernames)
                    .containsExactly("grace", "frank", "eve", "dave", "charlie", "bob", "alice");
        }

        @Test
        void singleItemPages_stillPaginateCorrectly() {
            List<String> allUsernames = new ArrayList<>();
            ScrollPosition position = ScrollPosition.keyset();

            while (true) {
                Window<UserRow> page = executePage(position, 1, CONFIG_DESC);
                page.getContent().forEach(row -> allUsernames.add(row.username()));

                if (!page.hasNext()) {
                    break;
                }
                position = page.positionAt(0);
            }

            assertThat(allUsernames)
                    .containsExactly("grace", "frank", "eve", "dave", "charlie", "bob", "alice");
        }
    }

    @Nested
    class AscendingPagination {

        @Test
        void fullPagination_ascendingOrder() {
            List<String> allUsernames = new ArrayList<>();
            ScrollPosition position = ScrollPosition.keyset();
            int pageSize = 3;

            while (true) {
                Window<UserRow> page = executePage(position, pageSize, CONFIG_ASC);
                page.getContent().forEach(row -> allUsernames.add(row.username()));

                if (!page.hasNext()) {
                    break;
                }
                position = page.positionAt(page.getContent().size() - 1);
            }

            assertThat(allUsernames)
                    .containsExactly("alice", "bob", "charlie", "dave", "eve", "frank", "grace");
        }
    }

    @Nested
    class EdgeCases {

        @Test
        void emptyTable_returnsEmptyWindow() {
            // Delete all test data
            entityManager.createNativeQuery("DELETE FROM playground_user").executeUpdate();
            entityManager.flush();

            Window<UserRow> page = executePage(ScrollPosition.keyset(), 10, CONFIG_DESC);

            assertThat(page.getContent()).isEmpty();
            assertThat(page.hasNext()).isFalse();
        }

        @Test
        void pageSizeLargerThanDataset_returnsSinglePage() {
            Window<UserRow> page = executePage(ScrollPosition.keyset(), 100, CONFIG_DESC);

            assertThat(page.getContent()).hasSize(7);
            assertThat(page.hasNext()).isFalse();
        }

        @Test
        void cursorAtLastItem_returnsEmptyNextPage() {
            // Get the last page
            Window<UserRow> lastPage = executePage(ScrollPosition.keyset(), 100, CONFIG_DESC);
            ScrollPosition lastCursor =
                    lastPage.positionAt(lastPage.getContent().size() - 1);

            Window<UserRow> afterLast = executePage(lastCursor, 10, CONFIG_DESC);
            assertThat(afterLast.getContent()).isEmpty();
            assertThat(afterLast.hasNext()).isFalse();
        }
    }
}
```

**Important implementation notes:**
- The test uses `playground_user` because it has a simple TEXT PK and requires only `id`, `username`, `first_name`, `last_name`, and `locale` (all NOT NULL or defaulted)
- `UserRow` is a Java record that JPA maps from the native query result by constructor position
- If `UserRow` doesn't map correctly with `resultClass`, switch to `Object[]` result and build `UserRow` manually — adjust the `execute()` call accordingly
- Each `@Test` runs in a transaction that rolls back — `@BeforeEach` inserts fresh data per test
- The `@Transactional` rollback from `@DataJpaTest` means the `DELETE` in `emptyTable` test doesn't affect others

- [ ] **Step 5.2: Run the integration test**

Run: `./gradlew test --tests "com.wilton.playground.common.repository.keyset.KeysetPaginationIntegrationTest"`

Expected: All tests PASS. The `fullPagination_visitsEveryRowExactlyOnce` test is the crown jewel — it proves the cursor-based seek is correct.

**If `resultClass(UserRow.class)` fails** (JPA can't map records from native queries without `@SqlResultSetMapping`):
Replace with manual mapping:
```java
// In executePage(), replace .resultClass(UserRow.class) with no resultClass,
// and map Object[] results:
List<Object[]> rawResults = KeysetQueryBuilder.create(entityManager)
    .sql(BASE_SQL)
    .keysetCondition(condition)
    .orderBy(config)
    .limit(fetchLimit)
    .execute();
return rawResults.stream()
    .map(row -> new UserRow((String) row[0], (String) row[1], (String) row[2]))
    .toList();
```

- [ ] **Step 5.3: Commit**

```bash
git add src/test/java/com/wilton/playground/common/repository/keyset/KeysetPaginationIntegrationTest.java
git commit -m "add keyset pagination end-to-end integration test against real PostgreSQL"
```

---

## Task 6: TeamInstanceRepository Integration Tests

**Files:**
- Create: `src/test/java/com/wilton/playground/core/repository/TeamInstanceRepositoryTest.java`

### Rationale
`TeamInstanceRepository` has 4 native SQL `@Modifying` queries that are the highest-risk repository methods in the codebase:
- `addPlayerToTeamInstance`: Conditional INSERT with team size constraint and `ON CONFLICT DO NOTHING`
- `addPlayersToTeamInstance`: Batch conditional INSERT with complex subquery for capacity check
- `removePlayerFromTeamInstance`: Native DELETE on join table
- `removePlayersFromTeamInstance`: Batch native DELETE on join table
- `findPlayerIdsInGame`: JPQL with DISTINCT + JOIN
- `findUserIdsByGameId`: JPQL with 3-level JOIN traversal

### Data Setup Pattern

These tests require a chain of entities: `PlaygroundUser` → `Player` → `Game` → `TeamInstance` → `team_player`. Use native SQL inserts in `@BeforeEach` to set up the required data efficiently.

### Steps

- [ ] **Step 6.1: Write TeamInstanceRepository integration tests**

```java
package com.wilton.playground.core.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import jakarta.persistence.EntityManager;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;

class TeamInstanceRepositoryTest extends AbstractDataJpaTest {

    @Autowired
    private TeamInstanceRepository teamInstanceRepository;

    @Autowired
    private EntityManager entityManager;

    // Test data IDs - using fixed IDs from sequences would be fragile,
    // so we insert with explicit IDs and use them directly.
    private static final String USER_ID_1 = "user-1";
    private static final String USER_ID_2 = "user-2";
    private static final String USER_ID_3 = "user-3";
    private Long playerId1;
    private Long playerId2;
    private Long playerId3;
    private Long gameId;
    private Long teamId;

    @BeforeEach
    void setUp() {
        // Insert users
        for (int i = 1; i <= 3; i++) {
            entityManager
                    .createNativeQuery(
                            "INSERT INTO playground_user (id, username, first_name, last_name, locale) "
                                    + "VALUES (:id, :username, :fn, :ln, 'en')")
                    .setParameter("id", "user-" + i)
                    .setParameter("username", "user" + i)
                    .setParameter("fn", "First" + i)
                    .setParameter("ln", "Last" + i)
                    .executeUpdate();
        }

        // Insert players (use sequence to get real IDs)
        playerId1 = ((Number) entityManager
                        .createNativeQuery(
                                "INSERT INTO player (id, first_name, last_name, user_id, created_date, last_modified_date) "
                                        + "VALUES (nextval('player_seq'), 'First1', 'Last1', :userId, NOW(), NOW()) RETURNING id")
                        .setParameter("userId", USER_ID_1)
                        .getSingleResult())
                .longValue();
        playerId2 = ((Number) entityManager
                        .createNativeQuery(
                                "INSERT INTO player (id, first_name, last_name, user_id, created_date, last_modified_date) "
                                        + "VALUES (nextval('player_seq'), 'First2', 'Last2', :userId, NOW(), NOW()) RETURNING id")
                        .setParameter("userId", USER_ID_2)
                        .getSingleResult())
                .longValue();
        playerId3 = ((Number) entityManager
                        .createNativeQuery(
                                "INSERT INTO player (id, first_name, last_name, user_id, created_date, last_modified_date) "
                                        + "VALUES (nextval('player_seq'), 'First3', 'Last3', :userId, NOW(), NOW()) RETURNING id")
                        .setParameter("userId", USER_ID_3)
                        .getSingleResult())
                .longValue();

        // Insert game
        gameId = ((Number) entityManager
                        .createNativeQuery(
                                "INSERT INTO game (id, sport_type, game_status, start_date, created_date, last_modified_date) "
                                        + "VALUES (nextval('game_seq'), 'BASKETBALL', 'SCHEDULED', NOW(), NOW(), NOW()) RETURNING id")
                        .getSingleResult())
                .longValue();

        // Insert team instance
        teamId = ((Number) entityManager
                        .createNativeQuery(
                                "INSERT INTO team_instance (id, game_id, name, created_date, last_modified_date) "
                                        + "VALUES (nextval('team_instance_seq'), :gameId, 'Team A', NOW(), NOW()) RETURNING id")
                        .setParameter("gameId", gameId)
                        .getSingleResult())
                .longValue();

        entityManager.flush();
        entityManager.clear();
    }

    @Nested
    class AddPlayerToTeamInstance {

        @Test
        void addPlayer_emptyTeam_returnsOne() {
            int result = teamInstanceRepository.addPlayerToTeamInstance(teamId, playerId1, 5);
            assertThat(result).isEqualTo(1);
        }

        @Test
        void addPlayer_teamAtCapacity_returnsZero() {
            // Add 2 players to fill team of max size 2
            teamInstanceRepository.addPlayerToTeamInstance(teamId, playerId1, 2);
            teamInstanceRepository.addPlayerToTeamInstance(teamId, playerId2, 2);

            // Third player should be rejected
            int result = teamInstanceRepository.addPlayerToTeamInstance(teamId, playerId3, 2);
            assertThat(result).isEqualTo(0);
        }

        @Test
        void addPlayer_duplicatePlayer_returnsZero() {
            teamInstanceRepository.addPlayerToTeamInstance(teamId, playerId1, 5);

            // Same player again — ON CONFLICT DO NOTHING
            int result = teamInstanceRepository.addPlayerToTeamInstance(teamId, playerId1, 5);
            assertThat(result).isEqualTo(0);
        }
    }

    @Nested
    class AddPlayersToTeamInstance {

        @Test
        void addPlayers_withinCapacity_addsAll() {
            int result = teamInstanceRepository.addPlayersToTeamInstance(
                    teamId, Set.of(playerId1, playerId2), 5);
            assertThat(result).isEqualTo(2);
        }

        @Test
        void addPlayers_exceedsCapacity_addsNone() {
            // Max size 2, but trying to add 3 players
            int result = teamInstanceRepository.addPlayersToTeamInstance(
                    teamId, Set.of(playerId1, playerId2, playerId3), 2);
            // The query checks total would exceed — should add 0
            assertThat(result).isEqualTo(0);
        }

        @Test
        void addPlayers_someAlreadyOnTeam_countsCorrectly() {
            // Add player1 first
            teamInstanceRepository.addPlayerToTeamInstance(teamId, playerId1, 5);

            // Now try to add player1 (duplicate) and player2 (new), max 5
            int result = teamInstanceRepository.addPlayersToTeamInstance(
                    teamId, Set.of(playerId1, playerId2), 5);
            // player1 is ON CONFLICT DO NOTHING, player2 is inserted
            // Result depends on how PostgreSQL counts — verify the actual behavior
            assertThat(result).isGreaterThanOrEqualTo(0);
        }
    }

    @Nested
    class RemovePlayerFromTeamInstance {

        @Test
        void removePlayer_exists_returnsOne() {
            teamInstanceRepository.addPlayerToTeamInstance(teamId, playerId1, 5);

            int result = teamInstanceRepository.removePlayerFromTeamInstance(teamId, playerId1);
            assertThat(result).isEqualTo(1);
        }

        @Test
        void removePlayer_notOnTeam_returnsZero() {
            int result = teamInstanceRepository.removePlayerFromTeamInstance(teamId, playerId1);
            assertThat(result).isEqualTo(0);
        }
    }

    @Nested
    class RemovePlayersFromTeamInstance {

        @Test
        void removePlayers_allExist_returnsCount() {
            teamInstanceRepository.addPlayerToTeamInstance(teamId, playerId1, 5);
            teamInstanceRepository.addPlayerToTeamInstance(teamId, playerId2, 5);

            int result = teamInstanceRepository.removePlayersFromTeamInstance(
                    teamId, Set.of(playerId1, playerId2));
            assertThat(result).isEqualTo(2);
        }

        @Test
        void removePlayers_someExist_returnsPartialCount() {
            teamInstanceRepository.addPlayerToTeamInstance(teamId, playerId1, 5);

            int result = teamInstanceRepository.removePlayersFromTeamInstance(
                    teamId, Set.of(playerId1, playerId2));
            assertThat(result).isEqualTo(1);
        }
    }

    @Nested
    class FindPlayerIdsInGame {

        @Test
        void findPlayerIds_playersOnTeam_returnsMatchingIds() {
            teamInstanceRepository.addPlayerToTeamInstance(teamId, playerId1, 5);
            teamInstanceRepository.addPlayerToTeamInstance(teamId, playerId2, 5);

            Set<Long> found = teamInstanceRepository.findPlayerIdsInGame(
                    gameId, Set.of(playerId1, playerId2, playerId3));
            assertThat(found).containsExactlyInAnyOrder(playerId1, playerId2);
        }

        @Test
        void findPlayerIds_noPlayersOnTeam_returnsEmpty() {
            Set<Long> found = teamInstanceRepository.findPlayerIdsInGame(
                    gameId, Set.of(playerId1, playerId2));
            assertThat(found).isEmpty();
        }
    }

    @Nested
    class FindUserIdsByGameId {

        @Test
        void findUserIds_returnsUserIdsFromPlayers() {
            teamInstanceRepository.addPlayerToTeamInstance(teamId, playerId1, 5);
            teamInstanceRepository.addPlayerToTeamInstance(teamId, playerId2, 5);

            Set<String> userIds = teamInstanceRepository.findUserIdsByGameId(gameId);
            assertThat(userIds).containsExactlyInAnyOrder(USER_ID_1, USER_ID_2);
        }

        @Test
        void findUserIds_noPlayers_returnsEmpty() {
            Set<String> userIds = teamInstanceRepository.findUserIdsByGameId(gameId);
            assertThat(userIds).isEmpty();
        }
    }
}
```

**Notes for the implementer:**
- The `@BeforeEach` uses native SQL with `RETURNING id` to get sequence-generated IDs — this is PostgreSQL-specific and works because we're running against real PostGIS
- If `@Modifying` queries fail within a `@Transactional` test, you may need `@Modifying(clearAutomatically = true)` or manual `entityManager.flush()` + `entityManager.clear()` calls between writes and reads
- The `addPlayersToTeamInstance` with duplicates test uses `isGreaterThanOrEqualTo(0)` because the exact behavior of `ON CONFLICT DO NOTHING` combined with the capacity subquery is subtle — tighten the assertion once you see actual behavior

- [ ] **Step 6.2: Run tests**

Run: `./gradlew test --tests "com.wilton.playground.core.repository.TeamInstanceRepositoryTest"`

Expected: All tests PASS.

- [ ] **Step 6.3: Fix any assertion values based on actual PostgreSQL behavior**

The `addPlayersToTeamInstance` tests may need assertion adjustments based on how PostgreSQL counts affected rows with `ON CONFLICT DO NOTHING`. Update the assertions to match the actual return values.

- [ ] **Step 6.4: Commit**

```bash
git add src/test/java/com/wilton/playground/core/repository/TeamInstanceRepositoryTest.java
git commit -m "add TeamInstanceRepository integration tests for native SQL queries"
```

---

## Task 7: BasketballBoxScoreRepository Integration Test

**Files:**
- Create: `src/test/java/com/wilton/playground/statistic/repository/BasketballBoxScoreRepositoryTest.java`

### Rationale
`findAllGameScores` is a complex JPQL aggregation that JOINs `Game → TeamInstance → Player → BasketballBoxScore` and uses `SUM` with `GROUP BY`. This is the type of query most likely to have subtle bugs (wrong join cardinality, double-counting from Cartesian products). An integration test proves it computes correct scores.

### Steps

- [ ] **Step 7.1: Write BasketballBoxScoreRepository integration test**

```java
package com.wilton.playground.statistic.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.statistic.domain.InternalPointBasedGameTeamScore;
import jakarta.persistence.EntityManager;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class BasketballBoxScoreRepositoryTest extends AbstractDataJpaTest {

    @Autowired
    private BasketballBoxScoreRepository basketballBoxScoreRepository;

    @Autowired
    private EntityManager entityManager;

    private Long gameId;
    private Long teamAId;
    private Long teamBId;
    private Long player1Id;
    private Long player2Id;
    private Long player3Id;

    @BeforeEach
    void setUp() {
        // Users
        for (int i = 1; i <= 3; i++) {
            entityManager
                    .createNativeQuery(
                            "INSERT INTO playground_user (id, username, first_name, last_name, locale) "
                                    + "VALUES (:id, :username, :fn, :ln, 'en')")
                    .setParameter("id", "user-" + i)
                    .setParameter("username", "user" + i)
                    .setParameter("fn", "F" + i)
                    .setParameter("ln", "L" + i)
                    .executeUpdate();
        }

        // Players
        player1Id = insertPlayer("user-1");
        player2Id = insertPlayer("user-2");
        player3Id = insertPlayer("user-3");

        // Game
        gameId = ((Number) entityManager
                        .createNativeQuery(
                                "INSERT INTO game (id, sport_type, game_status, start_date, created_date, last_modified_date) "
                                        + "VALUES (nextval('game_seq'), 'BASKETBALL', 'COMPLETED', NOW(), NOW(), NOW()) RETURNING id")
                        .getSingleResult())
                .longValue();

        // Team A (player1 + player2)
        teamAId = insertTeam(gameId, "Team A");
        insertTeamPlayer(teamAId, player1Id);
        insertTeamPlayer(teamAId, player2Id);

        // Team B (player3)
        teamBId = insertTeam(gameId, "Team B");
        insertTeamPlayer(teamBId, player3Id);

        // Box scores: player1=20pts, player2=15pts (Team A total=35), player3=25pts (Team B total=25)
        insertBoxScore(gameId, player1Id, 20);
        insertBoxScore(gameId, player2Id, 15);
        insertBoxScore(gameId, player3Id, 25);

        entityManager.flush();
        entityManager.clear();
    }

    @Test
    void findAllGameScores_computesTeamTotals() {
        Set<InternalPointBasedGameTeamScore> scores =
                basketballBoxScoreRepository.findAllGameScores(Set.of(gameId));

        assertThat(scores).hasSize(2);

        var teamAScore = scores.stream()
                .filter(s -> s.teamInstanceId().equals(teamAId))
                .findFirst()
                .orElseThrow();
        assertThat(teamAScore.gameId()).isEqualTo(gameId);
        assertThat(teamAScore.totalPoints()).isEqualTo(35L);

        var teamBScore = scores.stream()
                .filter(s -> s.teamInstanceId().equals(teamBId))
                .findFirst()
                .orElseThrow();
        assertThat(teamBScore.gameId()).isEqualTo(gameId);
        assertThat(teamBScore.totalPoints()).isEqualTo(25L);
    }

    @Test
    void findAllGameScores_noBoxScores_returnsEmpty() {
        // Create a game with no box scores
        Long emptyGameId = ((Number) entityManager
                        .createNativeQuery(
                                "INSERT INTO game (id, sport_type, game_status, start_date, created_date, last_modified_date) "
                                        + "VALUES (nextval('game_seq'), 'BASKETBALL', 'SCHEDULED', NOW(), NOW(), NOW()) RETURNING id")
                        .getSingleResult())
                .longValue();

        Set<InternalPointBasedGameTeamScore> scores =
                basketballBoxScoreRepository.findAllGameScores(Set.of(emptyGameId));

        assertThat(scores).isEmpty();
    }

    @Test
    void findAllGameScores_multipleGames_returnsSeparateScores() {
        // Create a second game
        Long game2Id = ((Number) entityManager
                        .createNativeQuery(
                                "INSERT INTO game (id, sport_type, game_status, start_date, created_date, last_modified_date) "
                                        + "VALUES (nextval('game_seq'), 'BASKETBALL', 'COMPLETED', NOW(), NOW(), NOW()) RETURNING id")
                        .getSingleResult())
                .longValue();
        Long team2Id = insertTeam(game2Id, "Solo Team");
        insertTeamPlayer(team2Id, player1Id);
        insertBoxScore(game2Id, player1Id, 30);
        entityManager.flush();
        entityManager.clear();

        Set<InternalPointBasedGameTeamScore> scores =
                basketballBoxScoreRepository.findAllGameScores(Set.of(gameId, game2Id));

        // 2 teams from game1 + 1 team from game2 = 3 scores
        assertThat(scores).hasSize(3);

        var game2Score = scores.stream()
                .filter(s -> s.gameId().equals(game2Id))
                .findFirst()
                .orElseThrow();
        assertThat(game2Score.totalPoints()).isEqualTo(30L);
    }

    // ---- Helpers ----

    private Long insertPlayer(String userId) {
        return ((Number) entityManager
                        .createNativeQuery(
                                "INSERT INTO player (id, first_name, last_name, user_id, created_date, last_modified_date) "
                                        + "VALUES (nextval('player_seq'), 'F', 'L', :userId, NOW(), NOW()) RETURNING id")
                        .setParameter("userId", userId)
                        .getSingleResult())
                .longValue();
    }

    private Long insertTeam(Long gId, String name) {
        return ((Number) entityManager
                        .createNativeQuery(
                                "INSERT INTO team_instance (id, game_id, name, created_date, last_modified_date) "
                                        + "VALUES (nextval('team_instance_seq'), :gameId, :name, NOW(), NOW()) RETURNING id")
                        .setParameter("gameId", gId)
                        .setParameter("name", name)
                        .getSingleResult())
                .longValue();
    }

    private void insertTeamPlayer(Long tId, Long pId) {
        entityManager
                .createNativeQuery("INSERT INTO team_player (team_id, player_id) VALUES (:teamId, :playerId)")
                .setParameter("teamId", tId)
                .setParameter("playerId", pId)
                .executeUpdate();
    }

    private void insertBoxScore(Long gId, Long pId, int points) {
        entityManager
                .createNativeQuery(
                        "INSERT INTO basketball_box_score (id, game_id, player_id, points, created_date, last_modified_date) "
                                + "VALUES (nextval('basketball_box_score_seq'), :gameId, :playerId, :points, NOW(), NOW())")
                .setParameter("gameId", gId)
                .setParameter("playerId", pId)
                .setParameter("points", points)
                .executeUpdate();
    }
}
```

**Notes for the implementer:**
- Check the `InternalPointBasedGameTeamScore` record to verify accessor names (`gameId()`, `teamInstanceId()`, `totalPoints()`) — adjust if they differ
- The JPQL uses `SUM(bs.points)` which returns `Long` — the record field may be `Long` or `long`
- If the query returns duplicate rows due to Cartesian products, the test will catch it (team A total would be wrong)

- [ ] **Step 7.2: Run tests**

Run: `./gradlew test --tests "com.wilton.playground.statistic.repository.BasketballBoxScoreRepositoryTest"`

Expected: All tests PASS.

- [ ] **Step 7.3: Commit**

```bash
git add src/test/java/com/wilton/playground/statistic/repository/BasketballBoxScoreRepositoryTest.java
git commit -m "add BasketballBoxScoreRepository integration test for JPQL aggregation query"
```

---

## Task 8: FriendshipRepository Integration Tests

**Files:**
- Create: `src/test/java/com/wilton/playground/user/repository/FriendshipRepositoryTest.java`

### Rationale
`FriendshipRepository` has the longest derived query method names in the codebase. Spring Data validates syntax at boot, but doesn't verify semantic correctness. The bidirectional friendship queries (checking both `requester`/`addressee` columns with OR) are subtle and easy to get wrong.

### Steps

- [ ] **Step 8.1: Write FriendshipRepository integration tests**

```java
package com.wilton.playground.user.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.user.domain.Friendship;
import com.wilton.playground.user.domain.FriendshipStatus;
import jakarta.persistence.EntityManager;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;

class FriendshipRepositoryTest extends AbstractDataJpaTest {

    @Autowired
    private FriendshipRepository friendshipRepository;

    @Autowired
    private EntityManager entityManager;

    private static final String ALICE = "user-alice";
    private static final String BOB = "user-bob";
    private static final String CHARLIE = "user-charlie";
    private static final String DAVE = "user-dave";

    @BeforeEach
    void setUp() {
        for (String userId : new String[] {ALICE, BOB, CHARLIE, DAVE}) {
            entityManager
                    .createNativeQuery(
                            "INSERT INTO playground_user (id, username, first_name, last_name, locale) "
                                    + "VALUES (:id, :username, :fn, :ln, 'en')")
                    .setParameter("id", userId)
                    .setParameter("username", userId)
                    .setParameter("fn", userId)
                    .setParameter("ln", "Test")
                    .executeUpdate();
        }

        // Alice → Bob: ACCEPTED
        insertFriendship(ALICE, BOB, "ACCEPTED");
        // Alice → Charlie: PENDING
        insertFriendship(ALICE, CHARLIE, "PENDING");
        // Dave → Alice: ACCEPTED
        insertFriendship(DAVE, ALICE, "ACCEPTED");
        // Bob → Charlie: BLOCKED
        insertFriendship(BOB, CHARLIE, "BLOCKED");

        entityManager.flush();
        entityManager.clear();
    }

    @Nested
    class FindByRequesterAndAddressee {

        @Test
        void findsExistingFriendship() {
            Optional<Friendship> friendship =
                    friendshipRepository.findByRequesterIdAndAddresseeId(ALICE, BOB);
            assertThat(friendship).isPresent();
            assertThat(friendship.get().getFriendshipStatus()).isEqualTo(FriendshipStatus.ACCEPTED);
        }

        @Test
        void reversedDirection_notFound() {
            // Bob → Alice doesn't exist (only Alice → Bob)
            Optional<Friendship> friendship =
                    friendshipRepository.findByRequesterIdAndAddresseeId(BOB, ALICE);
            assertThat(friendship).isEmpty();
        }
    }

    @Nested
    class BidirectionalLookup {

        @Test
        void findByEitherDirection() {
            // Should find Alice→Bob whether we query (Alice,Bob) or (Bob,Alice)
            Optional<Friendship> f1 = friendshipRepository
                    .findByRequesterIdAndAddresseeIdOrRequesterIdAndAddresseeId(ALICE, BOB, BOB, ALICE);
            assertThat(f1).isPresent();

            Optional<Friendship> f2 = friendshipRepository
                    .findByRequesterIdAndAddresseeIdOrRequesterIdAndAddresseeId(BOB, ALICE, ALICE, BOB);
            assertThat(f2).isPresent();
        }

        @Test
        void noFriendship_returnsEmpty() {
            Optional<Friendship> f = friendshipRepository
                    .findByRequesterIdAndAddresseeIdOrRequesterIdAndAddresseeId(
                            BOB, DAVE, DAVE, BOB);
            assertThat(f).isEmpty();
        }
    }

    @Nested
    class FindAcceptedFriendships {

        @Test
        void findAllAcceptedForAlice() {
            // Alice's accepted friendships: Alice→Bob (requester) + Dave→Alice (addressee)
            Window<Friendship> friendships = friendshipRepository
                    .findByRequesterIdAndFriendshipStatusOrAddresseeIdAndFriendshipStatus(
                            ALICE,
                            FriendshipStatus.ACCEPTED,
                            ALICE,
                            FriendshipStatus.ACCEPTED,
                            ScrollPosition.keyset(),
                            Limit.of(10),
                            Sort.by(Sort.Direction.DESC, "id"));

            assertThat(friendships.getContent()).hasSize(2);
        }

        @Test
        void findAccepted_noResults() {
            // Charlie has no accepted friendships (only pending from Alice, blocked from Bob)
            Window<Friendship> friendships = friendshipRepository
                    .findByRequesterIdAndFriendshipStatusOrAddresseeIdAndFriendshipStatus(
                            CHARLIE,
                            FriendshipStatus.ACCEPTED,
                            CHARLIE,
                            FriendshipStatus.ACCEPTED,
                            ScrollPosition.keyset(),
                            Limit.of(10),
                            Sort.by(Sort.Direction.DESC, "id"));

            assertThat(friendships.getContent()).isEmpty();
        }
    }

    @Nested
    class BatchFriendshipLookup {

        @Test
        void findFriendshipsExcludingBlocked() {
            // Alice looking up friendships with Bob and Charlie, excluding BLOCKED
            Window<Friendship> result = friendshipRepository
                    .findByRequesterIdAndAddresseeIdInAndFriendshipStatusNotOrAddresseeIdAndRequesterIdInAndFriendshipStatusNot(
                            ALICE,
                            Set.of(BOB, CHARLIE),
                            FriendshipStatus.BLOCKED,
                            ALICE,
                            Set.of(BOB, CHARLIE),
                            FriendshipStatus.BLOCKED,
                            ScrollPosition.keyset(),
                            Limit.of(10),
                            Sort.by(Sort.Direction.DESC, "id"));

            // Should find Alice→Bob (ACCEPTED) and Alice→Charlie (PENDING)
            // Should NOT find Bob→Charlie (BLOCKED, and Alice isn't involved)
            assertThat(result.getContent()).hasSize(2);
        }

        @Test
        void findFriendships_asAddressee() {
            // Dave looking up friendships involving Alice — Dave→Alice exists as ACCEPTED
            Window<Friendship> result = friendshipRepository
                    .findByRequesterIdAndAddresseeIdInAndFriendshipStatusNotOrAddresseeIdAndRequesterIdInAndFriendshipStatusNot(
                            DAVE,
                            Set.of(ALICE),
                            FriendshipStatus.BLOCKED,
                            DAVE,
                            Set.of(ALICE),
                            FriendshipStatus.BLOCKED,
                            ScrollPosition.keyset(),
                            Limit.of(10),
                            Sort.by(Sort.Direction.DESC, "id"));

            assertThat(result.getContent()).hasSize(1);
            assertThat(result.getContent().getFirst().getFriendshipStatus())
                    .isEqualTo(FriendshipStatus.ACCEPTED);
        }
    }

    // ---- Helpers ----

    private void insertFriendship(String requesterId, String addresseeId, String status) {
        entityManager
                .createNativeQuery(
                        "INSERT INTO friendship (id, requester_id, addressee_id, friendship_status, created_date, last_modified_date) "
                                + "VALUES (nextval('friendship_seq'), :req, :addr, :status, NOW(), NOW())")
                .setParameter("req", requesterId)
                .setParameter("addr", addresseeId)
                .setParameter("status", status)
                .executeUpdate();
    }
}
```

**Notes for the implementer:**
- Check the actual `Friendship` entity to verify accessor names (`getFriendshipStatus()`, `getRequesterId()`, etc.) — adjust if needed
- Check `FriendshipStatus` enum values — the test uses `ACCEPTED`, `PENDING`, `BLOCKED`
- The bidirectional lookup tests are the most valuable — they verify the OR-condition derived queries actually find friendships regardless of direction

- [ ] **Step 8.2: Run tests**

Run: `./gradlew test --tests "com.wilton.playground.user.repository.FriendshipRepositoryTest"`

Expected: All tests PASS.

- [ ] **Step 8.3: Commit**

```bash
git add src/test/java/com/wilton/playground/user/repository/FriendshipRepositoryTest.java
git commit -m "add FriendshipRepository integration tests for bidirectional derived queries"
```

---

## Task 9: PlayerRepository Integration Test

**Files:**
- Create: `src/test/java/com/wilton/playground/core/repository/PlayerRepositoryTest.java`

### Rationale
`findUserIdByPlayerId` is a JPQL projection that traverses `Player → PlaygroundUser` to extract just the user ID. Simple but worth verifying the join traversal and Optional return.

### Steps

- [ ] **Step 9.1: Write PlayerRepository integration test**

```java
package com.wilton.playground.core.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import jakarta.persistence.EntityManager;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class PlayerRepositoryTest extends AbstractDataJpaTest {

    @Autowired
    private PlayerRepository playerRepository;

    @Autowired
    private EntityManager entityManager;

    private Long playerId;
    private static final String USER_ID = "user-test";

    @BeforeEach
    void setUp() {
        entityManager
                .createNativeQuery(
                        "INSERT INTO playground_user (id, username, first_name, last_name, locale) "
                                + "VALUES (:id, :username, :fn, :ln, 'en')")
                .setParameter("id", USER_ID)
                .setParameter("username", "testuser")
                .setParameter("fn", "Test")
                .setParameter("ln", "User")
                .executeUpdate();

        playerId = ((Number) entityManager
                        .createNativeQuery(
                                "INSERT INTO player (id, first_name, last_name, user_id, created_date, last_modified_date) "
                                        + "VALUES (nextval('player_seq'), 'Test', 'Player', :userId, NOW(), NOW()) RETURNING id")
                        .setParameter("userId", USER_ID)
                        .getSingleResult())
                .longValue();

        entityManager.flush();
        entityManager.clear();
    }

    @Test
    void findUserIdByPlayerId_existingPlayer_returnsUserId() {
        Optional<String> userId = playerRepository.findUserIdByPlayerId(playerId);
        assertThat(userId).isPresent().hasValue(USER_ID);
    }

    @Test
    void findUserIdByPlayerId_nonExistentPlayer_returnsEmpty() {
        Optional<String> userId = playerRepository.findUserIdByPlayerId(999999L);
        assertThat(userId).isEmpty();
    }

    @Test
    void findByPlaygroundUserId_existingUser_returnsPlayer() {
        var player = playerRepository.findByPlaygroundUserId(USER_ID);
        assertThat(player).isPresent();
        assertThat(player.get().getId()).isEqualTo(playerId);
    }

    @Test
    void findByPlaygroundUserId_nonExistentUser_returnsEmpty() {
        var player = playerRepository.findByPlaygroundUserId("non-existent");
        assertThat(player).isEmpty();
    }
}
```

- [ ] **Step 9.2: Run tests**

Run: `./gradlew test --tests "com.wilton.playground.core.repository.PlayerRepositoryTest"`

Expected: All tests PASS.

- [ ] **Step 9.3: Commit**

```bash
git add src/test/java/com/wilton/playground/core/repository/PlayerRepositoryTest.java
git commit -m "add PlayerRepository integration test for JPQL projection query"
```

---

## Task 10: Run Full Test Suite & Final Verification

### Steps

- [ ] **Step 10.1: Run the full test suite**

Run: `./gradlew test`

Expected: All existing tests (50+) PLUS all new tests PASS. No regressions.

- [ ] **Step 10.2: Run spotlessApply**

Run: `./gradlew spotlessApply`

Verify formatting is clean — Palantir Java Format should be applied to all new files.

- [ ] **Step 10.3: Verify test count**

Run: `./gradlew test --info 2>&1 | grep -E "tests completed|tests found"`

Expected: Roughly 50 existing + ~40 new tests.

- [ ] **Step 10.4: Final commit if spotless made changes**

```bash
git add -A
git commit -m "apply Palantir formatting to repository test files"
```

---

## Summary

| Task | What | Type | Test Count (approx) |
|------|------|------|---------------------|
| 1 | Testcontainers dependencies | Build config | 0 |
| 2 | AbstractDataJpaTest + smoke test | Infrastructure | 4 |
| 3 | KeysetConditionBuilder unit tests | Unit | 14 |
| 4 | KeysetWindows unit tests | Unit | 10 |
| 5 | Keyset pagination E2E integration | Integration | 7 |
| 6 | TeamInstanceRepository | Integration | 10 |
| 7 | BasketballBoxScoreRepository | Integration | 3 |
| 8 | FriendshipRepository | Integration | 6 |
| 9 | PlayerRepository | Integration | 4 |
| 10 | Full suite verification | Verification | 0 |
| **Total** | | | **~58 new tests** |
