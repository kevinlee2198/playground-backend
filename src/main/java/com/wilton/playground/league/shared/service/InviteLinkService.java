package com.wilton.playground.league.shared.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.shared.domain.Community;
import com.wilton.playground.league.shared.domain.CommunityKind;
import com.wilton.playground.league.shared.domain.InviteLink;
import java.util.Optional;

public interface InviteLinkService {

    InviteLink share(CommunityKind kind, Long communityId, PlaygroundPrincipal principal);

    void revoke(Long linkId, PlaygroundPrincipal principal);

    Optional<InviteLink> findGood(Long communityId, PlaygroundPrincipal principal);

    Optional<Community> findCommunity(String token, PlaygroundPrincipal principal);

    Community join(String token, PlaygroundPrincipal principal);
}
