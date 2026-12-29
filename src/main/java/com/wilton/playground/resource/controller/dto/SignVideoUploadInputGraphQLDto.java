package com.wilton.playground.resource.controller.dto;

public record SignVideoUploadInputGraphQLDto(
        SignVideoPartInputGraphQLDto part, SignVideoCompletionInputGraphQLDto completion) {}
