package com.wilton.playground.league.shared.service;

import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.exception.GroupArchivedException;
import com.wilton.playground.league.exception.GroupNotFoundException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.exception.LeagueNotFoundException;
import com.wilton.playground.league.exception.OrganizationArchivedException;
import com.wilton.playground.league.exception.OrganizationNotFoundException;
import com.wilton.playground.league.shared.domain.Community;
import com.wilton.playground.league.shared.domain.CommunityKind;
import com.wilton.playground.league.shared.repository.CommunityRepository;
import jakarta.persistence.EntityManager;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class Communities {

    public static final String REQUEST_INDEX = "community_request_uidx";

    private final CommunityRepository communityRepository;
    private final EntityManager entityManager;

    @Autowired
    public Communities(CommunityRepository communityRepository, EntityManager entityManager) {
        this.communityRepository = communityRepository;
        this.entityManager = entityManager;
    }

    public <C extends Community> Optional<C> findCreated(Class<C> kind, UUID requestId, PlaygroundPrincipal principal) {
        Optional<Community> created = communityRepository.findByCreatedByUserIdAndRequestId(principal.id(), requestId);
        if (created.isPresent() && !kind.isInstance(created.get())) {
            throw new WrongStateException();
        }
        return created.map(kind::cast);
    }

    public List<Community> findAllById(Collection<Long> ids) {
        return communityRepository.findAllById(ids);
    }

    public void lock(Community community) {
        communityRepository.lock(community.getId());
        entityManager.refresh(community);
    }

    public Community lock(Long communityId) {
        Community community = communityRepository.findById(communityId).orElseThrow();
        lock(community);
        return community;
    }

    public Community lock(CommunityKind kind, Long communityId) {
        Community community = communityRepository
                .findById(communityId)
                .filter(found -> found.getKind() == kind)
                .orElseThrow(() -> notFound(kind, communityId));
        lock(community);
        return community;
    }

    public static void requireNotArchived(Community community) {
        if (community.isArchived()) {
            throw switch (community.getKind()) {
                case LEAGUE -> new LeagueArchivedException(community.getId());
                case GROUP -> new GroupArchivedException(community.getId());
                case ORGANIZATION -> new OrganizationArchivedException(community.getId());
            };
        }
    }

    public static RuntimeException notFound(CommunityKind kind, Long communityId) {
        return switch (kind) {
            case LEAGUE -> new LeagueNotFoundException(communityId);
            case GROUP -> new GroupNotFoundException(communityId);
            case ORGANIZATION -> new OrganizationNotFoundException(communityId);
        };
    }
}
