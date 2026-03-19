package com.wilton.playground.core.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.core.domain.GameMember;
import com.wilton.playground.core.repository.GameMemberRepository;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Window;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GameOwnershipResolver {
    private final GameMemberRepository gameMemberRepository;

    @Autowired
    public GameOwnershipResolver(GameMemberRepository gameMemberRepository) {
        this.gameMemberRepository = gameMemberRepository;
    }

    public record GameOwnership(String ownerId, List<String> editorIds) {}

    @Transactional(readOnly = true)
    public GameOwnership resolve(Long gameId) {
        var s = Scrollable.unbounded();
        Window<GameMember> members =
                gameMemberRepository.findWithUserByGameId(gameId, s.position(), s.limit(), s.sort());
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
