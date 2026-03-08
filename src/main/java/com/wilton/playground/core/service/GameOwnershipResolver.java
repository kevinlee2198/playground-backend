package com.wilton.playground.core.service;

import com.wilton.playground.core.domain.GameMember;
import com.wilton.playground.core.repository.GameMemberRepository;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GameOwnershipResolver {
    private final GameMemberRepository gameMemberRepository;

    public GameOwnershipResolver(GameMemberRepository gameMemberRepository) {
        this.gameMemberRepository = gameMemberRepository;
    }

    public record GameOwnership(String ownerId, List<String> editorIds) {}

    @Transactional(readOnly = true)
    public GameOwnership resolve(Long gameId) {
        List<GameMember> members = gameMemberRepository.findByGameId(gameId);
        String ownerId = null;
        List<String> editorIds = new ArrayList<>();
        for (GameMember m : members) {
            String uid = m.getUser().getId();
            switch (m.getRole()) {
                case OWNER -> ownerId = uid;
                case EDITOR -> editorIds.add(uid);
            }
        }
        return new GameOwnership(ownerId, editorIds);
    }
}
