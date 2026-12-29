package com.wilton.playground.common.repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

public final class MembershipRows {

    private static final String OF_ACCOUNT =
            " from membership m join person p on p.id = m.person_id where m.community_id = ? and p.user_id = ?";

    private final JdbcTemplate jdbc;

    @Autowired
    public MembershipRows(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void add(Long communityId, Long userId, String role) {
        add(communityId, userId, role, Instant.now(), null);
    }

    public void add(Long communityId, Long userId, String role, Instant joinedAt, Instant endedAt) {
        jdbc.update(
                "insert into membership (community_id, person_id, role, joined_at, ended_at)"
                        + " values (?, (select id from person where user_id = ? and source is null), ?, ?, ?)",
                communityId,
                userId,
                role,
                utc(joinedAt),
                utc(endedAt));
    }

    public void lock(Long communityId) {
        jdbc.queryForList("select id from membership where community_id = ? for update", Long.class, communityId);
    }

    public int all(Long communityId, Long userId) {
        return count(communityId, userId, "");
    }

    public int active(Long communityId, Long userId) {
        return count(communityId, userId, " and m.ended_at is null");
    }

    public int ended(Long communityId, Long userId) {
        return count(communityId, userId, " and m.ended_at is not null");
    }

    public int endedAsAdmin(Long communityId, Long userId) {
        return count(communityId, userId, " and m.ended_at is not null and m.role = 'ADMIN'");
    }

    public String howItEnded(Long communityId, Long userId) {
        return jdbc.queryForObject(
                "select case when m.ended_at is not null then coalesce(m.end_reason, 'LEFT') end" + OF_ACCOUNT,
                String.class,
                communityId,
                userId);
    }

    private int count(Long communityId, Long userId, String condition) {
        return jdbc.queryForObject("select count(*)" + OF_ACCOUNT + condition, Integer.class, communityId, userId);
    }

    private static OffsetDateTime utc(Instant instant) {
        return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
    }
}
