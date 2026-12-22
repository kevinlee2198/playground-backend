package com.wilton.playground.common.controller.dto.error;

import com.wilton.playground.common.exception.InvalidInputException;

public record InvalidInputError(String message, String field, String code) {

    public static String messageFor(String code) {
        return switch (code) {
            case "NULL_NOT_ALLOWED" -> "This field cannot be cleared.";
            case "MUST_BE_POSITIVE" -> "Must be greater than zero.";
            case "MUST_BE_FUTURE" -> "Must be in the future.";
            case "TARGET_NOT_ACCEPTING_MEDIA" -> "Media can't be added to this game right now.";
            case "TARGET_READ_ONLY" -> "This conversation is read-only.";
            case "UNSUPPORTED_FILE_TYPE" -> "This file type can't be uploaded here.";
            case "FILE_TOO_LARGE" -> "This file is too large.";
            case "TARGET_ARCHIVED" -> "This has been archived and can't be changed.";
            case "INVALID_TIME_ZONE" -> "Unknown time zone.";
            case "DATE_IN_FUTURE" -> "Pick a date that has already happened.";
            case "DATE_TOO_OLD" -> "Pick a date within the last 2 years.";
            case "TIME_NOT_ON_DATE" -> "The time must fall on the chosen date.";
            case "TIME_IN_FUTURE" -> "Pick a time that has already passed.";
            case "SIDE_EMPTY" -> "Give each side a name or add a player.";
            case "SIDE_SIZE" -> "This side has too many players.";
            case "NAME_NOT_ALLOWED" -> "Singles sides don't have names.";
            case "NAME_BLANK" -> "Enter a name.";
            case "DUPLICATE_PLAYER" -> "This person is already in this game.";
            case "PLAYER_NOT_IN_GAME" -> "This person isn't in this game.";
            case "NO_ROWS" -> "Add at least one player.";
            case "TOO_MANY_ROWS" -> "At most 200 players can be saved at once.";
            case "GUEST_NOT_FOUND" -> "This isn't one of your guests.";
            case "SCORE_INCOMPLETE" -> "Enter a score for both sides, or skip the score.";
            case "INVALID_SCORE" -> "This score doesn't match the game's sport.";
            case "VISIBILITY_NOT_ALLOWED" -> "This visibility isn't available for this game.";
            case "START_NOT_EDITABLE" -> "The date of this game can't be changed here.";
            case "STAT_ENTRY_MODE_FIXED" -> "Stat entry can't be changed on this game.";
            case "DESCRIPTION_TOO_LONG" -> "Use at most 1,000 characters.";
            case "NOT_A_LIVESTREAM" -> "Only a livestream can be ended.";
            default -> "Invalid value.";
        };
    }

    public static InvalidInputError from(InvalidInputException e) {
        return new InvalidInputError(messageFor(e.getCode()), e.getField(), e.getCode());
    }
}
