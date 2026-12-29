package com.wilton.playground.league.shared.service;

import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.shared.domain.Community;
import com.wilton.playground.league.shared.repository.CommunityRepository;
import jakarta.persistence.EntityManager;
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

    public void lock(Community community) {
        communityRepository.lock(community.getId());
        entityManager.refresh(community);
    }
}
