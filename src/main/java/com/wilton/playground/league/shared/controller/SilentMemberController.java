package com.wilton.playground.league.shared.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.core.controller.dto.GameAnswersGraphQLDto;
import com.wilton.playground.core.service.dto.AnswersOfGame;
import com.wilton.playground.league.shared.controller.dto.MemberGraphQLDto;
import com.wilton.playground.league.shared.service.MembershipService;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.web.bind.annotation.RestController;

@RestController
class SilentMemberController {

    private final MembershipService membershipService;

    @Autowired
    SilentMemberController(MembershipService membershipService) {
        this.membershipService = membershipService;
    }

    @SchemaMapping(typeName = "GameAnswers", field = "notAnswered")
    public Window<MemberGraphQLDto> notAnswered(GameAnswersGraphQLDto source, ScrollSubrange subrange) {
        AnswersOfGame answers = source.answers();
        if (answers.count().notAnswered() == null) {
            return null;
        }
        if (answers.groupId() == null) {
            return Window.from(List.of(), _ -> ScrollPosition.keyset(), false);
        }
        Scrollable scrollable = new Scrollable(
                GraphQLScrollUtil.defaultKeysetPosition(subrange),
                GraphQLScrollUtil.defaultLimit(subrange),
                Sort.by("id"));
        return membershipService
                .findMembersWithAccountExcept(answers.groupId(), answers.placeUserIds(), scrollable)
                .map(MemberGraphQLDto::of);
    }
}
