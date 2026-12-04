package com.wilton.playground.league.shared.service.dto;

import com.wilton.playground.league.shared.domain.InviteLink;

public record CreateInviteLinkResult(InviteLink inviteLink, String plaintextToken) {}
