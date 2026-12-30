package com.wilton.playground.user.service.impl;

import static com.wilton.playground.user.service.impl.TestPersonDisplayConfiguration.personDisplayWithKey;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.user.repository.UserBlockRepository;
import com.wilton.playground.user.service.BlockedUserContextImpl;
import com.wilton.playground.user.service.PersonDisplay;
import com.wilton.playground.user.service.PersonToShow;
import com.wilton.playground.user.service.ShownPerson;
import java.util.List;
import java.util.Map;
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

    private final PersonDisplay personDisplay = personDisplayWithKey("unit-test-only-person-display-key-0123456789");

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
    }

    @Nested
    class WithoutABlock {

        @Test
        void anAccount_isShownWithItsNameAndItsAccount() {
            assertThat(shownTo(blocksOf(), MEMBER)).containsEntry(MEMBER, new ShownPerson("Ann Lee", 10L));
        }

        @Test
        void aGuest_isShownWithTheTypedNameAndNoAccount() {
            assertThat(shownTo(blocksOf(), GUEST)).containsEntry(GUEST, new ShownPerson("Dave", null));
        }

        @Test
        void aClaimedGuest_isShownAsTheMember() {
            assertThat(shownTo(blocksOf(), CLAIMED_GUEST))
                    .containsEntry(CLAIMED_GUEST, new ShownPerson("Robert Hill", 11L));
        }

        @Test
        void aVisitor_whoHasNoBlocks_isShownEverybody() {
            assertThat(shownTo(null, MEMBER, GUEST))
                    .containsExactly(
                            Map.entry(MEMBER, new ShownPerson("Ann Lee", 10L)),
                            Map.entry(GUEST, new ShownPerson("Dave", null)));
        }
    }

    @Nested
    class InABlock {

        @Test
        void anAccount_isShownWithoutANameAndWithoutAnAccount() {
            assertThat(shownTo(blocksOf(10L), MEMBER)).containsEntry(MEMBER, NOTHING);
        }

        @Test
        void aClaimedGuest_doesNotShowTheTypedNameEither() {
            assertThat(shownTo(blocksOf(11L), CLAIMED_GUEST)).containsEntry(CLAIMED_GUEST, NOTHING);
        }

        @Test
        void aGuest_isStillShown() {
            assertThat(shownTo(blocksOf(10L, 11L), GUEST)).containsEntry(GUEST, new ShownPerson("Dave", null));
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
        assertThat(shownTo(blocksOf(10L, 11L), MEMBER, MEMBER_WITHOUT_A_NAME, CLAIMED_GUEST, GUEST))
                .containsExactly(
                        Map.entry(MEMBER_WITHOUT_A_NAME, new ShownPerson(null, 12L)),
                        Map.entry(GUEST, new ShownPerson("Dave", null)),
                        Map.entry(MEMBER, NOTHING),
                        Map.entry(CLAIMED_GUEST, NOTHING));
    }

    private Map<PersonToShow, ShownPerson> shownTo(BlockedUserContext viewersBlocks, PersonToShow... athletes) {
        return personDisplay.inGame(List.of(athletes), Function.identity(), viewersBlocks);
    }

    private BlockedUserContext blocksOf(Long... blockedIds) {
        when(userBlockRepository.findCounterpartIdsOf(VIEWER_ID)).thenReturn(Set.of(blockedIds));
        return new BlockedUserContextImpl(VIEWER_ID, userBlockRepository);
    }
}
