package com.wilton.playground.core.service.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;

public record GameStart(LocalDate date, LocalDateTime at, String timeZone) {}
