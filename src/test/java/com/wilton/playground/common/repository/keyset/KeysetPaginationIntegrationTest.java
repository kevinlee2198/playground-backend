package com.wilton.playground.common.repository.keyset;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.repository.AbstractDataJpaTest;
import jakarta.persistence.EntityManager;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;

class KeysetPaginationIntegrationTest extends AbstractDataJpaTest {

    @Autowired
    private EntityManager entityManager;

    private static final KeysetConfig<Object[]> CONFIG_DESC = KeysetConfig.builder(Object[].class)
            .column("username", String.class)
            .extractor(row -> (String) row[1])
            .descending()
            .done()
            .column("id", Long.class)
            .extractor(row -> ((Number) row[0]).longValue())
            .descending()
            .done()
            .build();

    private static final KeysetConfig<Object[]> CONFIG_ASC = KeysetConfig.builder(Object[].class)
            .column("username", String.class)
            .extractor(row -> (String) row[1])
            .ascending()
            .done()
            .column("id", Long.class)
            .extractor(row -> ((Number) row[0]).longValue())
            .ascending()
            .done()
            .build();

    private static final String BASE_SQL = "SELECT id, username FROM playground_user";

    @BeforeEach
    void insertTestData() {
        String[] users = {"alice", "bob", "charlie", "dave", "eve", "frank", "grace"};
        for (String user : users) {
            entityManager
                    .createNativeQuery(
                            "INSERT INTO playground_user (keycloak_sub, username, first_name, last_name, locale) "
                                    + "VALUES (:keycloakSub, :username, :firstName, :lastName, 'en')")
                    .setParameter("keycloakSub", "sub-" + user)
                    .setParameter("username", user)
                    .setParameter("firstName", user.substring(0, 1).toUpperCase() + user.substring(1))
                    .setParameter("lastName", "Test")
                    .executeUpdate();
        }
        entityManager.flush();
    }

    private Window<Object[]> executePage(ScrollPosition position, int limit, KeysetConfig<Object[]> config) {
        var scrollable = new Scrollable(position, Limit.of(limit), Sort.unsorted());
        return KeysetWindows.execute(
                scrollable,
                config,
                (condition, fetchLimit) -> KeysetQueryBuilder.create(entityManager)
                        .sql(BASE_SQL)
                        .keysetCondition(condition)
                        .orderBy(config)
                        .limit(fetchLimit)
                        .execute());
    }

    private static String username(Object[] row) {
        return (String) row[1];
    }

    @Nested
    class DescendingPagination {

        @Test
        void firstPage_returnsCorrectItems() {
            Window<Object[]> page1 = executePage(ScrollPosition.keyset(), 3, CONFIG_DESC);

            assertThat(page1.getContent()).hasSize(3);
            assertThat(page1.hasNext()).isTrue();
            assertThat(username(page1.getContent().get(0))).isEqualTo("grace");
            assertThat(username(page1.getContent().get(1))).isEqualTo("frank");
            assertThat(username(page1.getContent().get(2))).isEqualTo("eve");
        }

        @Test
        void fullPagination_visitsEveryRowExactlyOnce() {
            List<String> allUsernames = new ArrayList<>();
            ScrollPosition position = ScrollPosition.keyset();
            int pageSize = 3;

            while (true) {
                Window<Object[]> page = executePage(position, pageSize, CONFIG_DESC);
                page.getContent().forEach(row -> allUsernames.add(username(row)));

                if (!page.hasNext()) {
                    break;
                }
                position = page.positionAt(page.getContent().size() - 1);
            }

            assertThat(allUsernames).containsExactly("grace", "frank", "eve", "dave", "charlie", "bob", "alice");
        }

        @Test
        void singleItemPages_stillPaginateCorrectly() {
            List<String> allUsernames = new ArrayList<>();
            ScrollPosition position = ScrollPosition.keyset();

            while (true) {
                Window<Object[]> page = executePage(position, 1, CONFIG_DESC);
                page.getContent().forEach(row -> allUsernames.add(username(row)));

                if (!page.hasNext()) {
                    break;
                }
                position = page.positionAt(0);
            }

            assertThat(allUsernames).containsExactly("grace", "frank", "eve", "dave", "charlie", "bob", "alice");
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
                Window<Object[]> page = executePage(position, pageSize, CONFIG_ASC);
                page.getContent().forEach(row -> allUsernames.add(username(row)));

                if (!page.hasNext()) {
                    break;
                }
                position = page.positionAt(page.getContent().size() - 1);
            }

            assertThat(allUsernames).containsExactly("alice", "bob", "charlie", "dave", "eve", "frank", "grace");
        }
    }

    @Nested
    class EdgeCases {

        @Test
        void emptyTable_returnsEmptyWindow() {
            entityManager.createNativeQuery("DELETE FROM playground_user").executeUpdate();
            entityManager.flush();

            Window<Object[]> page = executePage(ScrollPosition.keyset(), 10, CONFIG_DESC);

            assertThat(page.getContent()).isEmpty();
            assertThat(page.hasNext()).isFalse();
        }

        @Test
        void pageSizeLargerThanDataset_returnsSinglePage() {
            Window<Object[]> page = executePage(ScrollPosition.keyset(), 100, CONFIG_DESC);

            assertThat(page.getContent()).hasSize(7);
            assertThat(page.hasNext()).isFalse();
        }

        @Test
        void cursorAtLastItem_returnsEmptyNextPage() {
            Window<Object[]> lastPage = executePage(ScrollPosition.keyset(), 100, CONFIG_DESC);
            ScrollPosition lastCursor =
                    lastPage.positionAt(lastPage.getContent().size() - 1);

            Window<Object[]> afterLast = executePage(lastCursor, 10, CONFIG_DESC);
            assertThat(afterLast.getContent()).isEmpty();
            assertThat(afterLast.hasNext()).isFalse();
        }
    }
}
