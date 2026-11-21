package com.wilton.playground.core.repository;

/** A game's id and its parent columns, from {@link GameRepository#findParentsByIdIn}. */
public interface GameParentRow {

    Long getId();

    Long getLeagueId();

    Long getGroupId();
}
