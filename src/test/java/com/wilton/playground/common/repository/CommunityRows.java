package com.wilton.playground.common.repository;

import org.springframework.jdbc.core.JdbcTemplate;

public final class CommunityRows {

    private final JdbcTemplate jdbc;

    public CommunityRows(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Long organization(Long creatorId, String name) {
        Long id = community("ORGANIZATION", creatorId, name);
        jdbc.update("insert into organization (id) values (?)", id);
        return id;
    }

    public Long league(Long organizationId, Long creatorId, String name) {
        return league(organizationId, creatorId, name, "PUBLIC");
    }

    public Long league(Long organizationId, Long creatorId, String name, String visibility) {
        Long id = community("LEAGUE", creatorId, name);
        jdbc.update("""
                        insert into league (id, organization_id, sport_type, visibility, timezone)
                        values (?, ?, 'BASKETBALL', ?, 'UTC')
                        """, id, organizationId, visibility);
        return id;
    }

    public Long season(Long leagueId, String name) {
        return jdbc.queryForObject(
                "insert into season (league_id, name) values (?, ?) returning id", Long.class, leagueId, name);
    }

    public void putInLeague(Long gameId, Long leagueId) {
        jdbc.update(
                "update game set season_id = (select max(id) from season where league_id = ?), kind = 'REGULAR',"
                        + " stat_entry_mode = null where id = ?",
                leagueId,
                gameId);
    }

    public Long group(Long creatorId, String name) {
        Long id = community("GROUP", creatorId, name);
        jdbc.update("insert into casual_group (id, timezone) values (?, 'UTC')", id);
        return id;
    }

    public Long gameSeries(Long groupId, String sportType) {
        return jdbc.queryForObject("""
                        insert into game_series (group_id, every_weeks, days, first_day, start_time, duration_minutes,
                                                 sport_type, game_defaults, request_id)
                        values (?, 1, '{MONDAY}', '2026-04-20', '18:00', 90, ?, '{}', gen_random_uuid()) returning id
                        """, Long.class, groupId, sportType);
    }

    private Long community(String kind, Long creatorId, String name) {
        return jdbc.queryForObject(
                "insert into community (kind, name, created_by_id) values (?, ?, ?) returning id",
                Long.class,
                kind,
                name,
                creatorId);
    }
}
