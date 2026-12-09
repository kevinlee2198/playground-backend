package com.wilton.playground.core.repository;

public final class GameLockSql {

    public static final String SINGLE_GAME = "id=$1 for no key update";

    public static final String GAMES_IN_ID_ORDER = "id for no key update";

    private GameLockSql() {}
}
