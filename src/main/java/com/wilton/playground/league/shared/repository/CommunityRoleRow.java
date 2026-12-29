package com.wilton.playground.league.shared.repository;

import com.wilton.playground.league.shared.domain.CommunityKind;
import com.wilton.playground.league.shared.domain.MembershipRole;

public interface CommunityRoleRow {

    Long getCommunityId();

    CommunityKind getKind();

    MembershipRole getRole();
}
