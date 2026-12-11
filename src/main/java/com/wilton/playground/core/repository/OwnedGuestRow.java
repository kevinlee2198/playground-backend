package com.wilton.playground.core.repository;

public interface OwnedGuestRow {

    Long getId();

    String getDisplayName();

    Long getAddedByUserId();

    String getSortName();

    Long getGameCount();
}
