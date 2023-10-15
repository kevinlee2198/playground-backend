package com.wilton.playground.game.service.dto;

public record PlayerSaveRequest(
        Long id,
        String firstName,
        String lastName,
        int age,
        Float height,
        Float weight
) {
}
