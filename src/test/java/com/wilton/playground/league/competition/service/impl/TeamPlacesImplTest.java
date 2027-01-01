package com.wilton.playground.league.competition.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.core.service.GameCommands;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.domain.LeagueTeamPlayer;
import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.domain.SeasonStatus;
import com.wilton.playground.league.competition.event.TeamPlayerChanged;
import com.wilton.playground.league.competition.repository.LeagueTeamPlayerRepository;
import com.wilton.playground.league.competition.service.impl.LeagueSeasons.SeasonInLeague;
import com.wilton.playground.league.competition.service.impl.LeagueSeasons.TeamInLeague;
import com.wilton.playground.league.shared.domain.MembershipEndReason;
import com.wilton.playground.league.shared.repository.InviteLinkRepository;
import com.wilton.playground.user.domain.Person;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.context.ApplicationEventPublisher;

class TeamPlacesImplTest {

    private static final Long LEAGUE_ID = 100L;
    private static final Long TEAM_ID = 11L;
    private static final Long PERSON_ID = 40L;
    private static final Long ADMIN_ID = 7L;
    private static final Instant ENDED_AT = Instant.parse("2026-05-01T18:00:00Z");

    @Mock
    private LeagueTeamPlayerRepository playerRepository;

    @Mock
    private InviteLinkRepository inviteLinkRepository;

    @Mock
    private LeagueSeasons leagueSeasons;

    @Mock
    private GameCommands gameCommands;

    @Mock
    private GameEventPublisher gameEventPublisher;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    private final Person person = Person.ofAccount(500L);
    private TeamPlacesImpl teamPlaces;
    private LeagueTeamPlayer place;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        teamPlaces = new TeamPlacesImpl(
                playerRepository,
                inviteLinkRepository,
                leagueSeasons,
                gameCommands,
                gameEventPublisher,
                eventPublisher);
        person.setId(PERSON_ID);
        place = new LeagueTeamPlayer(TEAM_ID, person, Instant.EPOCH);
        when(playerRepository.findActiveInLeague(PERSON_ID, LEAGUE_ID)).thenReturn(List.of(place));
    }

    @Test
    void leavingTheLeague_endsTheirPlacesWithIt_withoutAReasonOfTheirOwn() {
        seasonIs(SeasonStatus.ACTIVE);

        teamPlaces.leaveLeague(LEAGUE_ID, person, ENDED_AT, ADMIN_ID);

        assertThat(place.getEndedAt()).isEqualTo(ENDED_AT);
        assertThat(place.getEndReason()).isNull();
        verify(playerRepository).save(place);
        verify(eventPublisher).publishEvent(any(TeamPlayerChanged.class));
    }

    @Test
    void leavingTheLeague_afterTheSeason_tellsNobodyOfTheTeam() {
        seasonIs(SeasonStatus.COMPLETED);

        teamPlaces.leaveLeague(LEAGUE_ID, person, ENDED_AT, ADMIN_ID);

        assertThat(place.getEndedAt()).isEqualTo(ENDED_AT);
        verifyNoInteractions(eventPublisher);
    }

    @ParameterizedTest
    @CsvSource({"COMPLETED, true, CLAIMED", "ACTIVE, true,", "COMPLETED, false,"})
    void leavingTheLeague_keepsForTheRelease_onlyThePlaceOfATakenName_inASeasonThatIsOver(
            SeasonStatus status, boolean ofATakenName, MembershipEndReason reason) {
        seasonIs(status);
        Person takenName = Person.member("Sam", ADMIN_ID);
        takenName.setId(41L);
        takenName.setUserId(person.getUserId());
        LeagueTeamPlayer left = new LeagueTeamPlayer(TEAM_ID, ofATakenName ? takenName : person, Instant.EPOCH);
        when(playerRepository.findActiveInLeague(PERSON_ID, LEAGUE_ID)).thenReturn(List.of(left));

        teamPlaces.leaveLeague(LEAGUE_ID, person, ENDED_AT, ADMIN_ID);

        assertThat(left.getEndedAt()).isEqualTo(ENDED_AT);
        assertThat(left.getEndReason()).isEqualTo(reason);
    }

    private void seasonIs(SeasonStatus status) {
        Season season = new Season();
        season.setStatus(status);
        when(leagueSeasons.findTeams(Set.of(TEAM_ID)))
                .thenReturn(
                        Map.of(TEAM_ID, new TeamInLeague(new LeagueTeam(), new SeasonInLeague(season, new League()))));
    }
}
