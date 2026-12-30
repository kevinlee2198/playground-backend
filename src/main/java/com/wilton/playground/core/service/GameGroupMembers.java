package com.wilton.playground.core.service;

import java.util.Map;
import java.util.Set;

public interface GameGroupMembers {

    /** The accounts of the active members of each of these groups. A group without one is missing. */
    Map<Long, Set<Long>> accountIdsByGroupId(Set<Long> groupIds);
}
