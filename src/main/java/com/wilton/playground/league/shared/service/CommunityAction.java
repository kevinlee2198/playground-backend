package com.wilton.playground.league.shared.service;

public sealed interface CommunityAction permits LeagueAction, GroupAction, OrganizationAction {}
