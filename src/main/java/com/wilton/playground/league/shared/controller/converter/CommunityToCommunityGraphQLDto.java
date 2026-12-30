package com.wilton.playground.league.shared.controller.converter;

import com.wilton.playground.league.casual.controller.converter.GroupToGroupGraphQLDto;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.competition.controller.converter.LeagueToLeagueGraphQLDto;
import com.wilton.playground.league.competition.controller.converter.OrganizationToOrganizationGraphQLDto;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.Organization;
import com.wilton.playground.league.shared.controller.dto.CommunityGraphQLDto;
import com.wilton.playground.league.shared.domain.Community;
import org.springframework.core.convert.converter.Converter;

public class CommunityToCommunityGraphQLDto implements Converter<Community, CommunityGraphQLDto> {

    private final LeagueToLeagueGraphQLDto league = new LeagueToLeagueGraphQLDto();
    private final GroupToGroupGraphQLDto group = new GroupToGroupGraphQLDto();
    private final OrganizationToOrganizationGraphQLDto organization = new OrganizationToOrganizationGraphQLDto();

    @Override
    public CommunityGraphQLDto convert(Community source) {
        return switch (source.getKind()) {
            case LEAGUE -> league.convert((League) source);
            case GROUP -> group.convert((Group) source);
            case ORGANIZATION -> organization.convert((Organization) source);
        };
    }
}
