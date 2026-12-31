package com.wilton.playground.core.service;

import com.wilton.playground.core.repository.GameMemberRepository;
import com.wilton.playground.core.repository.GameMemberRoleRow;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GameOwnershipResolver {
    private final GameMemberRepository gameMemberRepository;

    @Autowired
    public GameOwnershipResolver(GameMemberRepository gameMemberRepository) {
        this.gameMemberRepository = gameMemberRepository;
    }

    public record GameOwnership(Long ownerId, List<Long> editorIds) {

        public Set<Long> ownerAndEditorIds() {
            Set<Long> ids = new HashSet<>(editorIds);
            if (ownerId != null) {
                ids.add(ownerId);
            }
            return ids;
        }
    }

    @Transactional(readOnly = true)
    public GameOwnership resolve(Long gameId) {
        Long ownerId = null;
        List<Long> editorIds = new ArrayList<>();
        for (GameMemberRoleRow m : gameMemberRepository.findRoleRowsByGameId(gameId)) {
            Long uid = m.getUserId();
            switch (m.getRole()) {
                case OWNER -> ownerId = uid;
                case EDITOR -> editorIds.add(uid);
            }
        }
        return new GameOwnership(ownerId, editorIds);
    }
}
