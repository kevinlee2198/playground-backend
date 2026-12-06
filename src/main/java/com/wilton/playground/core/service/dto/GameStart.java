package com.wilton.playground.core.service.dto;

import java.time.Instant;
import java.time.LocalDate;

public record GameStart(LocalDate date, Instant at, String timeZone) {}
