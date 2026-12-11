package com.wilton.playground.core.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.repository.GuestParticipantRepository;
import com.wilton.playground.core.repository.OwnedGuestRow;
import com.wilton.playground.core.service.GuestService;
import com.wilton.playground.core.service.dto.OwnedGuest;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.data.domain.KeysetScrollPosition;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;

class GuestServiceImplTest {

    private static final Long OWNER_ID = 42L;

    private final PlaygroundPrincipal principal = TestConstants.principal(OWNER_ID);

    @Mock
    private GuestParticipantRepository guestParticipantRepository;

    private GuestService guestService;

    private record Row(Long getId, String getDisplayName, Long getAddedByUserId, String getSortName, Long getGameCount)
            implements OwnedGuestRow {}

    private static Row row(long id, String displayName) {
        return new Row(id, displayName, OWNER_ID, displayName.toLowerCase(Locale.ROOT), 1L);
    }

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        guestService = new GuestServiceImpl(guestParticipantRepository);
    }

    private void assertInvalidCursor(ScrollPosition position) {
        assertThatThrownBy(() -> guestService.getOwnedGuests(null, position, 10, principal))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Invalid cursor.");
    }

    @Nested
    class FirstPage {

        @Test
        void firstPage_fetchesLimitPlusOne_ownerIsThePrincipal() {
            when(guestParticipantRepository.findOwnedGuests(OWNER_ID, "", 11)).thenReturn(List.of());

            guestService.getOwnedGuests(null, ScrollPosition.keyset(), 10, principal);

            verify(guestParticipantRepository).findOwnedGuests(OWNER_ID, "", 11);
            verifyNoMoreInteractions(guestParticipantRepository);
        }

        @Test
        void moreThanLimit_hasNextTrue_extraRowDropped() {
            when(guestParticipantRepository.findOwnedGuests(OWNER_ID, "", 3))
                    .thenReturn(List.of(row(1L, "Ann"), row(2L, "Bob"), row(3L, "Cy")));

            Window<OwnedGuest> window = guestService.getOwnedGuests(null, ScrollPosition.keyset(), 2, principal);

            assertThat(window.hasNext()).isTrue();
            assertThat(window.getContent()).extracting(OwnedGuest::id).containsExactly(1L, 2L);
        }

        @Test
        void exactlyLimit_hasNextFalse() {
            when(guestParticipantRepository.findOwnedGuests(OWNER_ID, "", 3))
                    .thenReturn(List.of(row(1L, "Ann"), row(2L, "Bob")));

            Window<OwnedGuest> window = guestService.getOwnedGuests(null, ScrollPosition.keyset(), 2, principal);

            assertThat(window.hasNext()).isFalse();
            assertThat(window.getContent()).extracting(OwnedGuest::id).containsExactly(1L, 2L);
        }

        @Test
        void positions_areSortNameAndId() {
            when(guestParticipantRepository.findOwnedGuests(OWNER_ID, "", 11))
                    .thenReturn(List.of(
                            new Row(7L, "Sam", OWNER_ID, "sam-sort", 3L), new Row(9L, "Zoe", OWNER_ID, "zoe", 1L)));

            Window<OwnedGuest> window = guestService.getOwnedGuests(null, ScrollPosition.keyset(), 10, principal);

            assertThat(window.getContent())
                    .containsExactly(new OwnedGuest(7L, "Sam", OWNER_ID, 3), new OwnedGuest(9L, "Zoe", OWNER_ID, 1));
            KeysetScrollPosition first = (KeysetScrollPosition) window.positionAt(0);
            assertThat(first.scrollsForward()).isTrue();
            assertThat(first.getKeys()).isEqualTo(Map.of("name", "sam-sort", "id", 7L));
            KeysetScrollPosition second = (KeysetScrollPosition) window.positionAt(1);
            assertThat(second.getKeys()).isEqualTo(Map.of("name", "zoe", "id", 9L));
        }
    }

    @Nested
    class AfterCursor {

        @Test
        void afterCursor_usesTheAfterQuery_integerIdNormalisedToLong() {
            when(guestParticipantRepository.findOwnedGuestsAfter(OWNER_ID, "", "sam", 7L, 11))
                    .thenReturn(List.of(row(8L, "Sam")));

            Window<OwnedGuest> window = guestService.getOwnedGuests(
                    null, ScrollPosition.forward(Map.of("name", "sam", "id", 7)), 10, principal);

            assertThat(window.getContent()).extracting(OwnedGuest::id).containsExactly(8L);
            verify(guestParticipantRepository).findOwnedGuestsAfter(OWNER_ID, "", "sam", 7L, 11);
            verifyNoMoreInteractions(guestParticipantRepository);
        }

        @Test
        void cursorWithoutNameOrId_invalidCursor_noQuery() {
            assertInvalidCursor(ScrollPosition.forward(Map.of("name", "sam")));
            assertInvalidCursor(ScrollPosition.forward(Map.of("id", 7)));

            verifyNoInteractions(guestParticipantRepository);
        }

        @Test
        void cursorWithExtraKeyOrWrongTypes_invalidCursor_noQuery() {
            assertInvalidCursor(ScrollPosition.forward(Map.of("name", "sam", "id", 7, "extra", 1)));
            assertInvalidCursor(ScrollPosition.forward(Map.of("name", 5, "id", 7)));
            assertInvalidCursor(ScrollPosition.forward(Map.of("name", "sam", "id", "7")));

            verifyNoInteractions(guestParticipantRepository);
        }

        @Test
        void cursorNameWithANul_invalidCursor_noQuery() {
            assertInvalidCursor(ScrollPosition.forward(Map.of("name", "s\u0000m", "id", 7)));

            verifyNoInteractions(guestParticipantRepository);
        }

        @Test
        void offsetPosition_invalidCursor_noQuery() {
            assertInvalidCursor(ScrollPosition.offset(5));

            verifyNoInteractions(guestParticipantRepository);
        }

        @Test
        void backwardPosition_invalidCursor_noQuery() {
            assertInvalidCursor(ScrollPosition.backward(Map.of("name", "sam", "id", 7)));
            assertInvalidCursor(ScrollPosition.keyset().backward());

            verifyNoInteractions(guestParticipantRepository);
        }
    }

    @Test
    void search_nullBecomesEmpty_otherwiseStripped() {
        when(guestParticipantRepository.findOwnedGuests(OWNER_ID, "", 11)).thenReturn(List.of());
        when(guestParticipantRepository.findOwnedGuests(OWNER_ID, "Sa", 11)).thenReturn(List.of());

        guestService.getOwnedGuests(null, ScrollPosition.keyset(), 10, principal);
        guestService.getOwnedGuests("  Sa ", ScrollPosition.keyset(), 10, principal);
        guestService.getOwnedGuests("　Sa ", ScrollPosition.keyset(), 10, principal);

        verify(guestParticipantRepository).findOwnedGuests(OWNER_ID, "", 11);
        verify(guestParticipantRepository, times(2)).findOwnedGuests(OWNER_ID, "Sa", 11);
        verifyNoMoreInteractions(guestParticipantRepository);
    }
}
