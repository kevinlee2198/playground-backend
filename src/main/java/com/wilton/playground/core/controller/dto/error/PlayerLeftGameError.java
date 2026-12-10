package com.wilton.playground.core.controller.dto.error;

import java.util.List;

public record PlayerLeftGameError(String message, List<Long> userIds) {}
