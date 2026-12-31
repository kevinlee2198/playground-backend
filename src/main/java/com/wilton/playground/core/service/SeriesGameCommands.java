package com.wilton.playground.core.service;

import com.wilton.playground.user.domain.Person;

/**
 * What a change of a group's series does to its games. A command asks no permission: the caller has asked. It runs only
 * inside the caller's transaction, which holds the share lock on the series' group and then the lock on the series, and
 * has loaded none of the games. It locks the games in ascending id order and tells their open pages.
 */
public interface SeriesGameCommands {

    /** Puts an account's own person in the coming games they have not answered, or has them wait where no place is free. */
    void putRegularIn(Long seriesId, Person regular);
}
