package com.wilton.playground.core.service.dto;

import com.wilton.playground.user.domain.PlaygroundUser;
import java.util.List;

public record ViewerFollowingUsersResult(List<PlaygroundUser> users) {}
