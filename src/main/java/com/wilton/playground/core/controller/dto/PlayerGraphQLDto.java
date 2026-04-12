package com.wilton.playground.core.controller.dto;

public record PlayerGraphQLDto(Long id, Integer age, Float height, Float weight, Long userId) {
    public PlayerGraphQLDto withFieldsRedacted() {
        return new PlayerGraphQLDto(this.id(), null, null, null, null);
    }
}
