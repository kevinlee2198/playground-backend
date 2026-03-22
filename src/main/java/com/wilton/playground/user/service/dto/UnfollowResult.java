package com.wilton.playground.user.service.dto;

import com.wilton.playground.user.domain.Follow;

public record UnfollowResult(Follow deletedFollow, boolean wasMutualFollow) {}
