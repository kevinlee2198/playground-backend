package com.wilton.playground.league.shared.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.common.repository.CommunityRows;
import com.wilton.playground.league.casual.repository.GroupRepository;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.repository.OrganizationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

class CommunityTablesTest extends AbstractDataJpaTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private LeagueRepository leagueRepository;

    @Autowired
    private GroupRepository groupRepository;

    @Autowired
    private OrganizationRepository organizationRepository;

    private Long creatorId;
    private Long organizationId;
    private Long groupId;

    @BeforeEach
    void anOrganizationAndAGroup() {
        creatorId = jdbc.queryForObject("""
                        insert into playground_user (keycloak_sub, username, display_name, locale)
                        values ('tables-founder', 'tables-founder', 'Founder', 'en-US') returning id
                        """, Long.class);
        CommunityRows communities = new CommunityRows(jdbc);
        organizationId = communities.organization(creatorId, "Metro");
        groupId = communities.group(creatorId, "Pickup");
    }

    @Test
    void aSeason_underTheIdOfAGroup_isRefused() {
        assertRefused(
                "season_league_id_fkey",
                "insert into season (league_id, name) values (%d, 'Spring')".formatted(groupId));
    }

    @Test
    void aLeague_withTheIdOfAGroup_isRefused() {
        assertRefused("league_is_a_community", leagueRow("LEAGUE"));
    }

    @Test
    void aLeague_thatSaysItIsAGroup_isRefused() {
        assertRefused("league_kind", leagueRow("GROUP"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "\t", "\n"})
    void aNameOfNothing_isRefused(String name) {
        assertRefused(
                "community_name_not_empty",
                "insert into community (kind, name, created_by_id) values ('GROUP', '%s', %d)"
                        .formatted(name, creatorId));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "\t", "\n"})
    void aSeasonNameOfNothing_isRefused(String name) {
        Long leagueId = new CommunityRows(jdbc).league(organizationId, creatorId, "Hoops");

        assertRefused(
                "season_name_not_empty",
                "insert into season (league_id, name) values (%d, '%s')".formatted(leagueId, name));
    }

    @ParameterizedTest
    @ValueSource(strings = {"LEAGUE", "GROUP"})
    void theNameOfALeagueAndAGroup_hasAtMostSixtyCharacters_andThatOfAnOrganizationMayHaveMore(String kind) {
        String insert = "insert into community (kind, name, created_by_id) values ('%s', repeat('x', %d), %d)";
        jdbc.update(insert.formatted(kind, 60, creatorId));
        jdbc.update(insert.formatted("ORGANIZATION", 61, creatorId));

        assertRefused("community_name_length", insert.formatted(kind, 61, creatorId));
    }

    @Test
    void theNameOfASeason_hasAtMostSixtyCharacters() {
        Long leagueId = new CommunityRows(jdbc).league(organizationId, creatorId, "Hoops");
        String insert = "insert into season (league_id, name) values (%d, repeat('x', %d))";
        jdbc.update(insert.formatted(leagueId, 60));

        assertRefused("season_name_length", insert.formatted(leagueId, 61));
    }

    @Test
    void theIdOfAGroup_isNeitherALeagueNorAnOrganization_alsoOnceTheGroupIsLoaded() {
        assertThat(leagueRepository.findById(groupId)).isEmpty();
        assertThat(groupRepository.findById(groupId)).isPresent();

        assertThat(leagueRepository.findById(groupId)).isEmpty();
        assertThat(organizationRepository.findById(groupId)).isEmpty();
    }

    private String leagueRow(String kind) {
        return """
                insert into league (id, kind, organization_id, sport_type, timezone)
                values (%d, '%s', %d, 'BASKETBALL', 'UTC')
                """.formatted(groupId, kind, organizationId);
    }

    private void assertRefused(String constraint, String insert) {
        assertThatThrownBy(() -> jdbc.update(insert))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasStackTraceContaining(constraint);
    }
}
