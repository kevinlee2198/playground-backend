package com.wilton.playground.user.controller.dto;

import com.wilton.playground.user.service.AccountState;

public record MyAccountGraphQLDto(AccountState state) {}
