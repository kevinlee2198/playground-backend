package com.wilton.playground.resource.controller.dto;

import java.util.List;

public record RequestUploadResponseGraphQLDto(
        String uploadUrl, List<UploadHeaderGraphQLDto> uploadHeaders, Long resourceId) {}
