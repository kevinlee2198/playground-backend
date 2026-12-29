package com.wilton.playground.common.repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

public final class MembershipRows {

    private final JdbcTemplate jdbc;

    @Autowired
    public MembershipRows(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void add(Long communityId, Long userId, String role) {
        add(communityId, userId, role, Instant.now(), null);
    }

    public void add(Long communityId, Long userId, String role, Instant joinedAt, Instant endedAt) {
        Table table = tableOf(communityId);
        if (table == Table.ORGANIZATION) {
            jdbc.update(
                    "insert into organization_admin (organization_id, user_id, accepted_at, departed_at)"
                            + " values (?, ?, ?, ?)",
                    communityId,
                    userId,
                    utc(joinedAt),
                    utc(endedAt));
            return;
        }
        jdbc.update(
                "insert into %s (%s, user_id, role, accepted_at, departed_at) values (?, ?, ?, ?, ?)"
                        .formatted(table.name, table.community),
                communityId,
                userId,
                role,
                utc(joinedAt),
                utc(endedAt));
    }

    public void lock(Long communityId) {
        Table table = tableOf(communityId);
        jdbc.queryForList(
                "select id from %s where %s = ? for update".formatted(table.name, table.community),
                Long.class,
                communityId);
    }

    public int all(Long communityId, Long userId) {
        return count(communityId, userId, "true");
    }

    public int active(Long communityId, Long userId) {
        return count(communityId, userId, "departed_at is null");
    }

    public int ended(Long communityId, Long userId) {
        return count(communityId, userId, "departed_at is not null");
    }

    public int endedAsAdmin(Long communityId, Long userId) {
        return count(communityId, userId, "departed_at is not null and role = 'ADMIN'");
    }

    public String howItEnded(Long communityId, Long userId) {
        Table table = tableOf(communityId);
        return jdbc.queryForObject(
                "select departure_reason from %s where %s = ? and user_id = ?".formatted(table.name, table.community),
                String.class,
                communityId,
                userId);
    }

    private int count(Long communityId, Long userId, String condition) {
        Table table = tableOf(communityId);
        return jdbc.queryForObject(
                "select count(*) from %s where %s = ? and user_id = ? and %s"
                        .formatted(table.name, table.community, condition),
                Integer.class,
                communityId,
                userId);
    }

    private Table tableOf(Long communityId) {
        return Table.valueOf(jdbc.queryForObject("select kind from community where id = ?", String.class, communityId));
    }

    private static OffsetDateTime utc(Instant instant) {
        return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
    }

    private enum Table {
        LEAGUE("league_membership", "league_id"),
        GROUP("group_membership", "group_id"),
        ORGANIZATION("organization_admin", "organization_id");

        private final String name;
        private final String community;

        Table(String name, String community) {
            this.name = name;
            this.community = community;
        }
    }
}
