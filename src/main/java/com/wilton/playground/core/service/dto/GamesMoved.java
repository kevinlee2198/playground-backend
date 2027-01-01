package com.wilton.playground.core.service.dto;

import java.util.Set;

/**
 * What moving games to one day did to them. A planned game that was on that day already is in neither set.
 *
 * @param toAnotherDay also those that were cancelled before
 * @param onAgain were cancelled and keep their day
 */
public record GamesMoved(Set<Long> toAnotherDay, Set<Long> onAgain) {}
