package com.wilton.playground.resource.controller.dto;

public record UploadContextInputGraphQLDto(
        UserProfilePictureUploadContextInputGraphQLDto userProfilePicture,
        GameMediaUploadContextInputGraphQLDto gameMedia,
        ChatMediaUploadContextInputGraphQLDto chatMedia,
        LeagueLogoUploadContextInputGraphQLDto leagueLogo,
        GroupLogoUploadContextInputGraphQLDto groupLogo,
        OrganizationLogoUploadContextInputGraphQLDto organizationLogo) {}
