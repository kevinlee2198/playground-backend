package com.wilton.playground.core.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.user.domain.Person;
import java.util.Collection;
import java.util.Map;

public interface GameParentMembers {

    /**
     * The persons behind these memberships, by membership id. Whoever is no active member of this league or group is
     * missing, and so is everybody if the caller may not see its members.
     */
    Map<Long, Person> findMembers(Long communityId, Collection<Long> memberIds, PlaygroundPrincipal principal);
}
