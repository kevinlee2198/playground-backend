package com.wilton.playground.league.casual.controller.dto;

import java.time.LocalDate;

public record RecurrenceEndInputGraphQLDto(LocalDate untilDate, Integer count) {}
