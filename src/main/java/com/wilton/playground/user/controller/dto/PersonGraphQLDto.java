package com.wilton.playground.user.controller.dto;

import com.wilton.playground.user.service.ShownPerson;

public record PersonGraphQLDto(String name, UserGraphQLDto user) {

    public static PersonGraphQLDto of(ShownPerson shown, UserGraphQLDto account) {
        return new PersonGraphQLDto(shown.name(), shown.accountId() == null ? null : account);
    }
}
