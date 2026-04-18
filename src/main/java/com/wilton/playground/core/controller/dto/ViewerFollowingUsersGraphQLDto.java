package com.wilton.playground.core.controller.dto;

import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import java.util.List;

public record ViewerFollowingUsersGraphQLDto(List<UserGraphQLDto> nodes) {}
