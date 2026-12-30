package com.wilton.playground.user.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.InputNotAcceptedException;
import com.wilton.playground.common.exception.SizeException;
import com.wilton.playground.user.domain.Person;
import com.wilton.playground.user.domain.PersonSource;
import com.wilton.playground.user.repository.PersonRepository;
import com.wilton.playground.user.service.PersonService;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class PersonServiceImplTest {

    private static final Long ADDER_ID = 7L;

    @Mock
    private PersonRepository personRepository;

    private PersonService service;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new PersonServiceImpl(personRepository);
    }

    @Nested
    class GetOwnPersons {

        @Test
        void oneForEachId_inTheirOrder_alsoForAnIdGivenTwice() {
            List<Long> ids = List.of(2L, 1L, 2L);
            Person first = Person.ofAccount(1L);
            Person second = Person.ofAccount(2L);
            when(personRepository.findByUserIdInAndSourceIsNull(ids)).thenReturn(List.of(first, second));

            assertThat(service.getOwnPersons(ids)).containsExactly(second, first, second);
        }

        @Test
        void anAccountWithoutOne_isAFaultOfOurs() {
            when(personRepository.findByUserIdInAndSourceIsNull(Set.of(1L, 2L)))
                    .thenReturn(List.of(Person.ofAccount(1L)));

            assertThatThrownBy(() -> service.getOwnPersons(Set.of(1L, 2L))).isInstanceOf(IllegalStateException.class);
        }
    }

    @Nested
    class AddGuest {

        @Test
        void savesTheStrippedName_whoTypedIt_andThatItWasAnOrganizer() {
            when(personRepository.save(any(Person.class))).thenAnswer(inv -> inv.getArgument(0));

            Person guest = service.addGuest("  Dave 　", ADDER_ID);

            assertThat(guest.getName()).isEqualTo("Dave");
            assertThat(guest.getAddedByUserId()).isEqualTo(ADDER_ID);
            assertThat(guest.getSource()).isEqualTo(PersonSource.ORGANIZER);
            assertThat(guest.getUserId()).isNull();
        }

        @ParameterizedTest
        @NullSource
        @ValueSource(strings = {"", "　　"})
        void withoutAName_isInput(String name) {
            assertThatThrownBy(() -> service.addGuest(name, ADDER_ID)).isInstanceOf(InputNotAcceptedException.class);

            verifyNoInteractions(personRepository);
        }

        @Test
        void nameOver50_isTooLong_50OnceStrippedIsNot() {
            when(personRepository.save(any(Person.class))).thenAnswer(inv -> inv.getArgument(0));

            assertThatThrownBy(() -> service.addGuest("g".repeat(51), ADDER_ID)).isInstanceOf(SizeException.class);
            assertThat(service.addGuest(" " + "g".repeat(50) + " ", ADDER_ID).getName())
                    .hasSize(50);
        }
    }

    @Nested
    class AMemberWithoutAnAccount {

        @BeforeEach
        void stubSave() {
            when(personRepository.save(any(Person.class))).thenAnswer(inv -> inv.getArgument(0));
        }

        @Test
        void isSavedWithTheStrippedName_andIsNoGuestOfWhoTypedIt() {
            Person member = service.addMember(" Sam ", ADDER_ID);

            assertThat(member.getName()).isEqualTo("Sam");
            assertThat(member.getAddedByUserId()).isEqualTo(ADDER_ID);
            assertThat(member.getSource()).isEqualTo(PersonSource.MEMBER);
            assertThat(member.getUserId()).isNull();
        }

        @Test
        void getsANewName_byTheSameRules() {
            Person member = Person.member("Sam", ADDER_ID);

            service.rename(member, " Samuel ");
            assertThat(member.getName()).isEqualTo("Samuel");

            assertThatThrownBy(() -> service.rename(member, " ")).isInstanceOf(InputNotAcceptedException.class);
            assertThatThrownBy(() -> service.rename(member, "s".repeat(51))).isInstanceOf(SizeException.class);
            assertThat(member.getName()).isEqualTo("Samuel");
        }
    }
}
