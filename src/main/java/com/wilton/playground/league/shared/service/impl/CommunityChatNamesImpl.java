package com.wilton.playground.league.shared.service.impl;

import com.wilton.playground.league.shared.domain.Community;
import com.wilton.playground.league.shared.repository.CommunityRepository;
import com.wilton.playground.notification.service.CommunityChatNames;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class CommunityChatNamesImpl implements CommunityChatNames {

    private final CommunityRepository communityRepository;

    @Autowired
    CommunityChatNamesImpl(CommunityRepository communityRepository) {
        this.communityRepository = communityRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public String nameOf(Long communityId) {
        return communityRepository.findById(communityId).map(Community::getName).orElse(null);
    }
}
