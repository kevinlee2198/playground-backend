package com.wilton.playground.core.service.dto;

/** {@code notAnswered} and {@code cannot} are null for a viewer who may not know them. */
public record AnswerCount(int in, Integer notAnswered, Integer cannot) {}
