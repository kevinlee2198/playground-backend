package com.wilton.playground.league.shared.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.shared.domain.CommunityKind;
import com.wilton.playground.league.shared.domain.InviteLink;
import com.wilton.playground.league.shared.service.dto.InviteLinkDestination;
import com.wilton.playground.league.shared.service.dto.JoinedByLink;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;

public interface InviteLinkService {

    InviteLink share(CommunityKind kind, Long communityId, PlaygroundPrincipal principal);

    InviteLink shareOfTeam(Long teamId, PlaygroundPrincipal principal);

    void revoke(Long linkId, PlaygroundPrincipal principal);

    Optional<InviteLink> findGood(Long communityId, PlaygroundPrincipal principal);

    Map<Long, InviteLink> findGoodOfTeams(Collection<Long> teamIds, PlaygroundPrincipal principal);

    Optional<InviteLinkDestination> findDestination(String token, PlaygroundPrincipal principal);

    JoinedByLink join(String token, boolean asCaptain, PlaygroundPrincipal principal);
}
