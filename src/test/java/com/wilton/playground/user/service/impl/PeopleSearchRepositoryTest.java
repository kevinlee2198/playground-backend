package com.wilton.playground.user.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.common.repository.AdvisoryLock;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.PersonRepository;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.repository.SignInRemovalRepository;
import com.wilton.playground.user.service.PlaygroundUserService;
import jakarta.persistence.EntityManager;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.jdbc.core.JdbcTemplate;

class PeopleSearchRepositoryTest extends AbstractDataJpaTest {

    private static final Long VIEWER_ID = 1L;
    private static final PlaygroundPrincipal VIEWER = new PlaygroundPrincipal(
            VIEWER_ID, "viewer", null, null, null, "Viewer", Set.of(), Locale.US, new ConcurrentHashMap<>());

    @Autowired
    private PlaygroundUserRepository users;

    @Autowired
    private PersonRepository persons;

    @Autowired
    private SignInRemovalRepository removals;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbc;

    private PlaygroundUserService service;
    private long nextId = VIEWER_ID;

    @BeforeEach
    void setUp() {
        service = new PlaygroundUserServiceImpl(
                users, persons, removals, entityManager, new AdvisoryLock(entityManager), _ -> {});
        person("viewer", "Viewer", null, null);
    }

    @Nested
    class Matching {

        @ParameterizedTest(name = "\"{0}\" finds {1}, {2}, {3} {4}")
        @CsvSource({
            "hoop,         hoopstar42, Someone,              ,          ",
            "h,            hoopstar42, Someone,              ,          ",
            "alex,         p1,         Alexander Richardson, ,          ",
            "rich,         p1,         Alexander Richardson, ,          ",
            "ri,           p1,         Alexander Richardson, ,          ",
            "ALEX,         p1,         alexander,            ,          ",
            "alex,         p1,         ALEXANDER,            ,          ",
            "amel,         p1,         Amélie,               ,          ",
            "amél,         p1,         Amelie,               ,          ",
            "xand,         p1,         Alexander,            ,          ",
            "mar,          p1,         Anne-Marie,           ,          ",
            "alexander r,  p1,         Alexander Richardson, ,          ",
            "obrien,       p1,         Ciara O'Brien,        ,          ",
            "o’brien,      p1,         Ciara O'Brien,        ,          ",
            "brien,        p1,         Ciara O'Brien,        ,          ",
            "john.d,       john.doe,   Someone,              ,          ",
            "'  alex ',    p1,         Alexander,            ,          ",
            "alex,         p1,         Someone,              Alexander, ",
            "richardson,   p1,         Someone,              ,          Richardson",
            "alexander ri, p1,         Someone,              Alexander, Richardson",
            "alex ri,      p1,         Someone,              Alexander, Richardson",
            "ri alex,      p1,         Someone,              Alexander, Richardson",
            "some rich,    p1,         Someone,              Alexander, Richardson",
        })
        void finds(String query, String username, String displayName, String firstName, String lastName) {
            person(username, displayName, firstName, lastName);

            assertThat(search(query)).containsExactly(username);
        }

        @Test
        void findsAnAccentWrittenAsALetterAndAMark() {
            person("p1", "Ame\u0301lie", null, null);

            assertThat(search("amélie")).containsExactly("p1");
        }

        @ParameterizedTest(name = "\"{0}\" finds nobody")
        @ValueSource(strings = {"sam", "alex sam", "alex le", "le", "%", "_", "", "  "})
        void findsNobody(String query) {
            person("p1", "Alexander", null, null);

            assertThat(search(query)).isEmpty();
        }
    }

    @Nested
    class HiddenRealName {

        private Long hidden;

        @BeforeEach
        void aPrivatePerson() {
            hidden = person("quietone", "Quiet", "Alexander", "Richardson");
            jdbc.update("INSERT INTO user_preferences (user_id, profile_visibility) VALUES (?, 'PRIVATE')", hidden);
        }

        @Test
        void findsNobodyForAPersonWhoMayNotSeeIt() {
            assertThat(search("alex")).isEmpty();
            assertThat(search("quiet alex")).isEmpty();
            assertThat(search("quiet")).containsExactly("quietone");
        }

        @Test
        void doesNotMoveThePersonUpForAPersonWhoMayNotSeeIt() {
            person("newer", "Unquiet", null, null);
            jdbc.update(
                    "UPDATE playground_user SET display_name = 'Unquiet', username = 'p1', first_name = 'Quiet' WHERE id = ?",
                    hidden);

            assertThat(search("quiet")).containsExactly("newer", "p1");
        }

        @Test
        void findsThePersonForAFollower() {
            follow(hidden);

            assertThat(search("alex")).containsExactly("quietone");
        }
    }

    @Nested
    class Order {

        @Test
        void exactThenBeginningThenMiddle_followedPeopleFirstInEach_thenTheNewest() {
            person("p1", "Malex", null, null);
            Long followedMiddle = person("p2", "Balex", null, null);
            person("p3", "Alex", null, null);
            person("p4", "Alexander", null, null);
            Long followedBeginning = person("p5", "Sam Alexis", null, null);
            person("p6", "Alexa", null, null);
            person("p7", "Calex", null, null);
            follow(followedMiddle);
            follow(followedBeginning);

            List<String> expected = List.of("p3", "p5", "p6", "p4", "p2", "p7", "p1");

            assertThat(search("alex")).isEqualTo(expected);
            assertThat(walk("alex", 2)).isEqualTo(expected);
        }

        @Test
        void severalWords_allBeginningsBeforeAMiddle() {
            person("p1", "Alexander Richardson", null, null);
            person("p2", "Malex Richardson", null, null);

            assertThat(search("ri alex")).containsExactly("p1", "p2");
        }
    }

    private List<String> search(String query) {
        return page(query, ScrollPosition.keyset(), 50).stream()
                .map(PlaygroundUser::getUsername)
                .toList();
    }

    private List<String> walk(String query, int pageSize) {
        List<String> usernames = new ArrayList<>();
        Window<PlaygroundUser> page = page(query, ScrollPosition.keyset(), pageSize);
        page.forEach(user -> usernames.add(user.getUsername()));
        while (page.hasNext()) {
            assertThat(usernames).hasSizeLessThan(50);
            page = page(query, page.positionAt(page.size() - 1), pageSize);
            page.forEach(user -> usernames.add(user.getUsername()));
        }
        return usernames;
    }

    private Window<PlaygroundUser> page(String query, ScrollPosition position, int size) {
        return service.searchUsers(query, Scrollable.ofSize(size).withPosition(position), VIEWER, null);
    }

    private Long person(String username, String displayName, String firstName, String lastName) {
        long id = nextId++;
        jdbc.update(
                "INSERT INTO playground_user (id, keycloak_sub, username, display_name, first_name, last_name, locale) "
                        + "VALUES (?, ?, ?, ?, ?, ?, 'en-US')",
                id,
                "sub-" + id,
                username,
                displayName,
                firstName,
                lastName);
        return id;
    }

    private void follow(Long followedId) {
        jdbc.update(
                "INSERT INTO follow (follower_id, following_id, created_date) VALUES (?, ?, now())",
                VIEWER_ID,
                followedId);
    }
}
