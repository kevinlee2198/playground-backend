package com.wilton.playground.resource.controller.dto;

public record UploadContextInputGraphQLDto(
        UserProfilePictureUploadContextGraphQLDto userProfilePicture,
        GameMediaUploadContextGraphQLDto gameMedia,
        ChatMediaUploadContextGraphQLDto chatMedia) {}
