package com.wilton.playground.league.shared.service.impl;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.service.GameParentMembers;
import com.wilton.playground.league.shared.domain.Membership;
import com.wilton.playground.league.shared.repository.MembershipRepository;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.ResourceKinds;
import com.wilton.playground.user.domain.Person;
import java.util.Collection;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
class GameParentMembersImpl implements GameParentMembers {

    private final MembershipRepository membershipRepository;
    private final LeaguePermissionContext permissionContext;

    @Autowired
    GameParentMembersImpl(MembershipRepository membershipRepository, LeaguePermissionContext permissionContext) {
        this.membershipRepository = membershipRepository;
        this.permissionContext = permissionContext;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, Person> findMembers(Long communityId, Collection<Long> memberIds, PlaygroundPrincipal principal) {
        if (!permissionContext.isListAllowed(principal, ResourceKinds.MEMBERSHIP, communityId)) {
            return Map.of();
        }
        return membershipRepository.findByIdInAndEndedAtIsNull(memberIds).stream()
                .filter(member -> member.getCommunityId().equals(communityId))
                .collect(Collectors.toMap(Membership::getId, Membership::getPerson));
    }
}
