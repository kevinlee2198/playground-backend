package com.wilton.playground.integration;

import org.springframework.jdbc.core.JdbcTemplate;

final class GameRolesByHand {

    private GameRolesByHand() {}

    static void makeOwner(JdbcTemplate jdbcTemplate, String gameId, Long userId) {
        jdbcTemplate.update("DELETE FROM game_member WHERE game_id = ? AND role = 'OWNER'", Long.valueOf(gameId));
        add(jdbcTemplate, gameId, userId, "OWNER");
    }

    static void makeEditor(JdbcTemplate jdbcTemplate, String gameId, Long userId) {
        add(jdbcTemplate, gameId, userId, "EDITOR");
    }

    private static void add(JdbcTemplate jdbcTemplate, String gameId, Long userId, String role) {
        jdbcTemplate.update(
                "INSERT INTO game_member (game_id, user_id, role) VALUES (?, ?, ?)",
                Long.valueOf(gameId),
                userId,
                role);
    }
}
