package com.wilton.playground.core.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

import com.wilton.playground.core.repository.IndividualParticipantRepository;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

public class GameParticipantUserIdResolverTest {

    private GameParticipantUserIdResolver resolver;

    @Mock
    private TeamInstanceRepository teamInstanceRepository;

    @Mock
    private IndividualParticipantRepository individualParticipantRepository;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        resolver = new GameParticipantUserIdResolver(teamInstanceRepository, individualParticipantRepository);
    }

    @Nested
    class ResolveParticipantUserIds {

        @Test
        void teamOnly_returnsTeamPlayerUserIds() {
            when(teamInstanceRepository.findUserIdsByGameId(1L)).thenReturn(Set.of("user-a", "user-b"));
            when(individualParticipantRepository.findUserIdsByGameId(1L)).thenReturn(Set.of());

            Set<String> result = resolver.resolveParticipantUserIds(1L);

            assertEquals(Set.of("user-a", "user-b"), result);
        }

        @Test
        void individualOnly_returnsIndividualParticipantUserIds() {
            when(teamInstanceRepository.findUserIdsByGameId(1L)).thenReturn(Set.of());
            when(individualParticipantRepository.findUserIdsByGameId(1L)).thenReturn(Set.of("user-x", "user-y"));

            Set<String> result = resolver.resolveParticipantUserIds(1L);

            assertEquals(Set.of("user-x", "user-y"), result);
        }

        @Test
        void bothTeamAndIndividual_returnsCombinedUnion() {
            when(teamInstanceRepository.findUserIdsByGameId(1L)).thenReturn(Set.of("user-a", "user-b"));
            when(individualParticipantRepository.findUserIdsByGameId(1L)).thenReturn(Set.of("user-c"));

            Set<String> result = resolver.resolveParticipantUserIds(1L);

            assertEquals(Set.of("user-a", "user-b", "user-c"), result);
        }

        @Test
        void noParticipants_returnsEmptySet() {
            when(teamInstanceRepository.findUserIdsByGameId(1L)).thenReturn(Set.of());
            when(individualParticipantRepository.findUserIdsByGameId(1L)).thenReturn(Set.of());

            Set<String> result = resolver.resolveParticipantUserIds(1L);

            assertTrue(result.isEmpty());
        }

        @Test
        void overlappingUserIds_deduplicatedInUnion() {
            when(teamInstanceRepository.findUserIdsByGameId(1L)).thenReturn(Set.of("user-a", "user-b"));
            when(individualParticipantRepository.findUserIdsByGameId(1L)).thenReturn(Set.of("user-a", "user-c"));

            Set<String> result = resolver.resolveParticipantUserIds(1L);

            assertEquals(Set.of("user-a", "user-b", "user-c"), result);
        }

        @Test
        void differentGames_queriedIndependently() {
            when(teamInstanceRepository.findUserIdsByGameId(1L)).thenReturn(Set.of("user-a"));
            when(individualParticipantRepository.findUserIdsByGameId(1L)).thenReturn(Set.of());
            when(teamInstanceRepository.findUserIdsByGameId(2L)).thenReturn(Set.of("user-b"));
            when(individualParticipantRepository.findUserIdsByGameId(2L)).thenReturn(Set.of());

            Set<String> game1Result = resolver.resolveParticipantUserIds(1L);
            Set<String> game2Result = resolver.resolveParticipantUserIds(2L);

            assertEquals(Set.of("user-a"), game1Result);
            assertEquals(Set.of("user-b"), game2Result);
        }
    }
}
