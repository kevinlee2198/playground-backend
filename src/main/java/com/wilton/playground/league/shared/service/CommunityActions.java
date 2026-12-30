package com.wilton.playground.league.shared.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import java.util.Map;
import java.util.Set;

public interface CommunityActions {

    Map<CommunityQuestion, Boolean> can(Set<CommunityQuestion> questions, PlaygroundPrincipal principal);

    Map<MemberQuestion, Boolean> canOnMembers(Set<MemberQuestion> questions, PlaygroundPrincipal principal);
}
