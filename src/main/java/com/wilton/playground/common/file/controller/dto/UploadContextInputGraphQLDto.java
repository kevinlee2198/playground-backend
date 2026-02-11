package com.wilton.playground.common.file.controller.dto;

public record UploadContextInputGraphQLDto(
        UserProfilePictureUploadContextGraphQLDto userProfilePicture,
        GameMediaUploadContextGraphQLDto gameMedia,
        ChatMediaUploadContextGraphQLDto chatMedia) {}
