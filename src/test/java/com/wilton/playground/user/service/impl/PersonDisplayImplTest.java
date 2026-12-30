package com.wilton.playground.user.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.user.repository.UserBlockRepository;
import com.wilton.playground.user.service.BlockedUserContextImpl;
import com.wilton.playground.user.service.PersonDisplay;
import com.wilton.playground.user.service.PersonToShow;
import com.wilton.playground.user.service.ShownPerson;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class PersonDisplayImplTest {

    private static final Long VIEWER_ID = 1L;

    private static final PersonToShow MEMBER = new PersonToShow(null, 10L, "Ann Lee");
    private static final PersonToShow GUEST = new PersonToShow("Dave", null, null);
    private static final PersonToShow CLAIMED_GUEST = new PersonToShow("Bobby", 11L, "Robert Hill");
    private static final PersonToShow MEMBER_WITHOUT_A_NAME = new PersonToShow(null, 12L, null);

    private static final ShownPerson NOTHING = new ShownPerson(null, null);

    @Mock
    private UserBlockRepository userBlockRepository;

    private final PersonDisplay personDisplay = new PersonDisplayImpl();

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
    }

    @Nested
    class WithoutABlock {

        @Test
        void anAccount_isShownWithItsNameAndItsAccount() {
            assertThat(personDisplay.inGame(MEMBER, blocksOf())).isEqualTo(new ShownPerson("Ann Lee", 10L));
        }

        @Test
        void aGuest_isShownWithTheTypedNameAndNoAccount() {
            assertThat(personDisplay.inGame(GUEST, blocksOf())).isEqualTo(new ShownPerson("Dave", null));
        }

        @Test
        void aClaimedGuest_isShownAsTheMember() {
            assertThat(personDisplay.inGame(CLAIMED_GUEST, blocksOf())).isEqualTo(new ShownPerson("Robert Hill", 11L));
        }

        @Test
        void aVisitor_whoHasNoBlocks_isShownEverybody() {
            assertThat(personDisplay.inGame(MEMBER, null)).isEqualTo(new ShownPerson("Ann Lee", 10L));
            assertThat(personDisplay.inGame(GUEST, null)).isEqualTo(new ShownPerson("Dave", null));
        }
    }

    @Nested
    class InABlock {

        @Test
        void anAccount_isShownWithoutANameAndWithoutAnAccount() {
            assertThat(personDisplay.inGame(MEMBER, blocksOf(10L))).isEqualTo(NOTHING);
        }

        @Test
        void aClaimedGuest_doesNotShowTheTypedNameEither() {
            assertThat(personDisplay.inGame(CLAIMED_GUEST, blocksOf(11L))).isEqualTo(NOTHING);
        }

        @Test
        void aGuest_isStillShown() {
            assertThat(personDisplay.inGame(GUEST, blocksOf(10L, 11L))).isEqualTo(new ShownPerson("Dave", null));
        }
    }

    @Nested
    class InALeagueGroupOrOrganization {

        @Test
        void aTypedName_isShownToFellowMembers() {
            assertThat(personDisplay.toFellowMember(GUEST, blocksOf())).isEqualTo(new ShownPerson("Dave", null));
        }

        @Test
        void aTypedName_isShownToOutsiders_onlyByAPublicLeague() {
            assertThat(personDisplay.toOutsider(GUEST, true, blocksOf())).isEqualTo(new ShownPerson("Dave", null));
            assertThat(personDisplay.toOutsider(GUEST, true, null)).isEqualTo(new ShownPerson("Dave", null));
            assertThat(personDisplay.toOutsider(GUEST, false, blocksOf())).isEqualTo(NOTHING);
            assertThat(personDisplay.toOutsider(GUEST, false, null)).isEqualTo(NOTHING);
        }

        @Test
        void anAccount_isShownToOutsiders_unlessThereIsABlock() {
            for (boolean inPublicLeague : new boolean[] {true, false}) {
                assertThat(personDisplay.toOutsider(MEMBER, inPublicLeague, blocksOf()))
                        .isEqualTo(new ShownPerson("Ann Lee", 10L));
                assertThat(personDisplay.toOutsider(MEMBER, inPublicLeague, blocksOf(10L)))
                        .isEqualTo(NOTHING);
            }
        }

        @Test
        void aPersonOfWhomNothingIsKnown_hasNoName() {
            assertThat(personDisplay.toFellowMember(new PersonToShow(null, null, null), blocksOf()))
                    .isEqualTo(NOTHING);
        }
    }

    @Test
    void athletesOfWhomNothingIsShown_comeLast_andTheOthersKeepTheirOrder() {
        List<PersonToShow> athletes = List.of(MEMBER, MEMBER_WITHOUT_A_NAME, CLAIMED_GUEST, GUEST);

        assertThat(personDisplay.inOrder(athletes, Function.identity(), blocksOf(10L, 11L)))
                .containsExactly(MEMBER_WITHOUT_A_NAME, GUEST, MEMBER, CLAIMED_GUEST);
    }

    private BlockedUserContext blocksOf(Long... blockedIds) {
        when(userBlockRepository.findCounterpartIdsOf(VIEWER_ID)).thenReturn(Set.of(blockedIds));
        return new BlockedUserContextImpl(VIEWER_ID, userBlockRepository);
    }
}
