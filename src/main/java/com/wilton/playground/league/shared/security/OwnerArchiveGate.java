package com.wilton.playground.league.shared.security;

import com.wilton.playground.core.service.GameParentArchiveLookup;
import com.wilton.playground.league.exception.GroupArchivedException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.repository.CommunityRepository;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class OwnerArchiveGate implements GameParentArchiveLookup {

    private final CommunityRepository communityRepository;

    @Autowired
    public OwnerArchiveGate(CommunityRepository communityRepository) {
        this.communityRepository = communityRepository;
    }

    public Set<Long> archivedIds(Collection<Long> communityIds) {
        return communityIds.isEmpty() ? Set.of() : communityRepository.findArchivedIds(communityIds);
    }

    public boolean lockArchived(Long communityId) {
        return communityRepository.lockArchivedForShare(communityId).orElse(false);
    }

    @Override
    public ArchivedParents lockArchived(Set<Long> leagueIds, Set<Long> groupIds) {
        Set<Long> inIdOrder = new TreeSet<>(leagueIds);
        inIdOrder.addAll(groupIds);
        Set<Long> archivedIds = new HashSet<>();
        for (Long communityId : inIdOrder) {
            if (lockArchived(communityId)) {
                archivedIds.add(communityId);
            }
        }
        return parents(archivedIds, leagueIds, groupIds);
    }

    @Override
    public ArchivedParents archived(Set<Long> leagueIds, Set<Long> groupIds) {
        Set<Long> communityIds = new HashSet<>(leagueIds);
        communityIds.addAll(groupIds);
        return parents(archivedIds(communityIds), leagueIds, groupIds);
    }

    private static ArchivedParents parents(Set<Long> archivedIds, Set<Long> leagueIds, Set<Long> groupIds) {
        Set<Long> archivedLeagueIds = new HashSet<>(leagueIds);
        archivedLeagueIds.retainAll(archivedIds);
        Set<Long> archivedGroupIds = new HashSet<>(groupIds);
        archivedGroupIds.retainAll(archivedIds);
        return new ArchivedParents(archivedLeagueIds, archivedGroupIds);
    }

    public void requireNotArchived(OwnerType ownerType, Long ownerId) {
        if (lockArchived(ownerId)) {
            throw switch (ownerType) {
                case LEAGUE -> new LeagueArchivedException(ownerId);
                case GROUP -> new GroupArchivedException(ownerId);
            };
        }
    }
}
