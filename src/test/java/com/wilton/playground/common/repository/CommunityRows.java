package com.wilton.playground.common.repository;

import org.springframework.jdbc.core.JdbcTemplate;

public final class CommunityRows {

    private final JdbcTemplate jdbc;

    public CommunityRows(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Long organization(Long creatorId, String name) {
        return jdbc.queryForObject(
                "insert into organization (name, created_by_id) values (?, ?) returning id",
                Long.class,
                name,
                creatorId);
    }

    public Long league(Long organizationId, Long creatorId, String name) {
        return league(organizationId, creatorId, name, "PUBLIC");
    }

    public Long league(Long organizationId, Long creatorId, String name, String visibility) {
        return jdbc.queryForObject("""
                        insert into league (organization_id, name, sport_type, visibility, timezone, created_by_id)
                        values (?, ?, 'BASKETBALL', ?, 'UTC', ?) returning id
                        """, Long.class, organizationId, name, visibility, creatorId);
    }

    public Long group(Long creatorId, String name) {
        return jdbc.queryForObject(
                "insert into casual_group (name, timezone, created_by_id) values (?, 'UTC', ?) returning id",
                Long.class,
                name,
                creatorId);
    }
}
