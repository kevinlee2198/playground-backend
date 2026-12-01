package com.wilton.playground.core.controller.dto.error;

import java.util.List;

public record PlayerNotAddableError(String message, List<Long> userIds) {}
