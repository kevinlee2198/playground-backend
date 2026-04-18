package com.wilton.playground.core.service.dto;

import com.wilton.playground.user.domain.PlaygroundUser;
import java.util.List;

/**
 * Wrapper holding the capped list of following users for a game (server cap: 10).
 */
public record ViewerFollowingUsersResult(List<PlaygroundUser> users) {}
