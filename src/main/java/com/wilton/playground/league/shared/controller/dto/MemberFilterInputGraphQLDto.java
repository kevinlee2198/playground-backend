package com.wilton.playground.league.shared.controller.dto;

public record MemberFilterInputGraphQLDto(String nameContains, Long withoutTeamInSeasonId) {}
