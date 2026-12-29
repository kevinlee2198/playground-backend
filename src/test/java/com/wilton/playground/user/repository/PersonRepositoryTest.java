package com.wilton.playground.user.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.user.domain.Person;
import com.wilton.playground.user.domain.PersonSource;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

@Tag("conventions")
class PersonRepositoryTest extends AbstractDataJpaTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PersonRepository personRepository;

    private long accountId;
    private long otherAccountId;

    @BeforeEach
    void seedAccounts() {
        accountId = insertAccount(80L);
        otherAccountId = insertAccount(81L);
    }

    @Nested
    class TheTableRefuses {

        @Test
        void neitherAnAccountNorAName() {
            assertViolates("person_account_or_name", null, null, accountId, "ORGANIZER");
        }

        @Test
        void anOwnRowWithAName() {
            assertViolates("person_own_row", accountId, "Dave", null, null);
        }

        @Test
        void anOwnRowThatSomebodyAdded() {
            assertViolates("person_own_row", accountId, null, otherAccountId, null);
        }

        @Test
        void aTypedNameWithoutASource() {
            assertViolates("person_own_row", null, "Dave", accountId, null);
        }

        @Test
        void anUnknownSource() {
            assertViolates("person_source_chk", null, "Dave", accountId, "OTHER");
        }

        @Test
        void aNameOf51CodePoints() {
            assertViolates("person_name_len", null, "a".repeat(51), accountId, "ORGANIZER");
        }

        @Test
        void anEmptyName() {
            assertViolates("person_name_len", null, "", accountId, "ORGANIZER");
        }

        @Test
        void aSecondOwnRowOfAnAccount() {
            insert(accountId, null, null, null);

            assertViolates("person_own_row_uq", accountId, null, null, null);
        }
    }

    @Nested
    class TheTableAccepts {

        @Test
        void oneOwnRowForEachAccount() {
            insert(accountId, null, null, null);
            insert(otherAccountId, null, null, null);

            assertThat(personRepository.count()).isEqualTo(2);
        }

        @ParameterizedTest
        @EnumSource(PersonSource.class)
        void aTypedNameOfEverySource(PersonSource source) {
            long id = insert(null, "Dave", accountId, source.name());

            assertThat(personRepository.findById(id)).get().satisfies(person -> {
                assertThat(person.getName()).isEqualTo("Dave");
                assertThat(person.getSource()).isEqualTo(source);
            });
        }

        @Test
        void aNameOf50MultiByteCodePoints() {
            long id = insert(null, "é".repeat(50), accountId, "ORGANIZER");

            assertThat(personRepository.findById(id)).isPresent();
        }

        @Test
        void moreRowsOfAnAccount_thatBeganAsTypedNames_withOrWithoutTheName() {
            long ownId = insert(accountId, null, null, null);
            insert(accountId, "Dave", otherAccountId, "ORGANIZER");
            insert(accountId, "Dave", otherAccountId, "MEMBER");
            insert(accountId, null, otherAccountId, "ORGANIZER");

            assertThat(personRepository.findByUserIdAndSourceIsNull(accountId))
                    .get()
                    .extracting(Person::getId)
                    .isEqualTo(ownId);
        }
    }

    @Test
    void anAccountWithAPerson_orWhoAddedOne_isNotDeleted() {
        insert(accountId, null, null, null);
        insert(null, "Dave", otherAccountId, "ORGANIZER");

        assertThat(jdbc.queryForList("""
                        select conname from pg_constraint
                        where contype = 'f' and conrelid = 'person'::regclass and confdeltype = 'a'
                        """, String.class))
                .containsExactlyInAnyOrder("fk_person_user", "fk_person_added_by");
        assertThatThrownBy(() -> jdbc.update("DELETE FROM playground_user WHERE id = ?", accountId))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("fk_person_user");
    }

    @Test
    void everyForeignKey_hasALeadingIndex() {
        assertThat(jdbc.queryForList("""
                        select a.attname
                        from pg_constraint c
                        join pg_attribute a on a.attrelid = c.conrelid and a.attnum = c.conkey[1]
                        where c.contype = 'f'
                          and c.conrelid = 'person'::regclass
                          and not exists (
                            select 1 from pg_index i
                            where i.indrelid = c.conrelid and i.indkey[0] = c.conkey[1] and i.indpred is null)
                        """, String.class)).isEmpty();
    }

    @Test
    void findByIdInAndAddedByUserIdAndSource_onlyTheAddersOwnOfThatSource() {
        long guestId = insert(null, "Kim", accountId, "ORGANIZER");
        long memberId = insert(null, "Lee", accountId, "MEMBER");
        long guestOfAnotherId = insert(null, "Max", otherAccountId, "ORGANIZER");
        long ownId = insert(accountId, null, null, null);
        long missingId = ownId + 1000;

        assertThat(personRepository.findByIdInAndAddedByUserIdAndSource(
                        List.of(guestId, memberId, guestOfAnotherId, ownId, missingId),
                        accountId,
                        PersonSource.ORGANIZER))
                .extracting(Person::getId)
                .containsExactly(guestId);
    }

    private void assertViolates(String constraint, Long userId, String name, Long addedByUserId, String source) {
        assertThatThrownBy(() -> insert(userId, name, addedByUserId, source))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("\"" + constraint + "\"");
    }

    private long insert(Long userId, String name, Long addedByUserId, String source) {
        return jdbc.queryForObject(
                "INSERT INTO person (user_id, name, added_by_user_id, source) VALUES (?, ?, ?, ?) RETURNING id",
                Long.class,
                userId,
                name,
                addedByUserId,
                source);
    }

    private long insertAccount(long id) {
        jdbc.update(
                "INSERT INTO playground_user (id, keycloak_sub, username, locale) VALUES (?, ?, ?, 'en')",
                id,
                "person-sub-" + id,
                "person-" + id);
        return id;
    }
}
