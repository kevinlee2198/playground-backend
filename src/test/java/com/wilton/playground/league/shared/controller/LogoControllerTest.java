package com.wilton.playground.league.shared.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.league.casual.controller.dto.GroupGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.LeagueGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.OrganizationGraphQLDto;
import com.wilton.playground.resource.controller.dto.ImageResourceGraphQLDto;
import com.wilton.playground.resource.controller.dto.ResourceGraphQLDto;
import com.wilton.playground.resource.domain.ResourceMetadata;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.service.ResourceService;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.convert.ConversionService;

class LogoControllerTest {

    private ResourceService resourceService;
    private ConversionService conversionService;
    private LogoController controller;

    @BeforeEach
    void setUp() {
        resourceService = mock(ResourceService.class);
        conversionService = mock(ConversionService.class);
        controller = new LogoController(resourceService, conversionService);
    }

    @Test
    void leagueLogo_oneLookupForTheBatch_nullWhenUnset() {
        LeagueGraphQLDto league1 = league(1L);
        LeagueGraphQLDto league2 = league(2L);
        LeagueGraphQLDto league3 = league(3L);
        ResourceMetadata row = mock(ResourceMetadata.class);
        ImageResourceGraphQLDto converted = new ImageResourceGraphQLDto();
        when(resourceService.getCurrentByOwners(eq(UploadPurpose.LEAGUE_LOGO), any()))
                .thenReturn(Map.of(1L, row));
        when(conversionService.convert(row, ResourceGraphQLDto.class)).thenReturn(converted);

        Map<LeagueGraphQLDto, ResourceGraphQLDto> result = controller.leagueLogo(List.of(league1, league2, league3));

        verify(resourceService).getCurrentByOwners(UploadPurpose.LEAGUE_LOGO, Set.of(1L, 2L, 3L));
        verifyNoMoreInteractions(resourceService);
        assertThat(result).containsOnlyKeys(league1, league2, league3);
        assertThat(result.get(league1)).isSameAs(converted);
        assertThat(result.get(league2)).isNull();
        assertThat(result.get(league3)).isNull();
    }

    @Test
    void leagueLogo_sameOwnerTwiceInBatch_bothGetTheLogoFromOneDeduplicatedLookup() {
        LeagueGraphQLDto first = league(1L);
        LeagueGraphQLDto second = league(1L);
        ResourceMetadata row = mock(ResourceMetadata.class);
        ImageResourceGraphQLDto converted = new ImageResourceGraphQLDto();
        when(resourceService.getCurrentByOwners(eq(UploadPurpose.LEAGUE_LOGO), any()))
                .thenReturn(Map.of(1L, row));
        when(conversionService.convert(row, ResourceGraphQLDto.class)).thenReturn(converted);

        Map<LeagueGraphQLDto, ResourceGraphQLDto> result = controller.leagueLogo(List.of(first, second));

        verify(resourceService).getCurrentByOwners(UploadPurpose.LEAGUE_LOGO, Set.of(1L));
        verifyNoMoreInteractions(resourceService);
        assertThat(result).containsOnlyKeys(first, second);
        assertThat(result.get(first)).isSameAs(converted);
        assertThat(result.get(second)).isSameAs(converted);
    }

    @Test
    void groupLogo_and_organizationLogo_askTheirOwnPurpose() {
        GroupGraphQLDto group = new GroupGraphQLDto();
        group.setId(7L);
        OrganizationGraphQLDto organization = new OrganizationGraphQLDto();
        organization.setId(9L);
        when(resourceService.getCurrentByOwners(any(), any())).thenReturn(Map.of());

        Map<GroupGraphQLDto, ResourceGraphQLDto> groups = controller.groupLogo(List.of(group));
        Map<OrganizationGraphQLDto, ResourceGraphQLDto> organizations =
                controller.organizationLogo(List.of(organization));

        verify(resourceService).getCurrentByOwners(UploadPurpose.GROUP_LOGO, Set.of(7L));
        verify(resourceService).getCurrentByOwners(UploadPurpose.ORGANIZATION_LOGO, Set.of(9L));
        assertThat(groups).containsOnlyKeys(group).containsEntry(group, null);
        assertThat(organizations).containsOnlyKeys(organization).containsEntry(organization, null);
    }

    private static LeagueGraphQLDto league(Long id) {
        LeagueGraphQLDto dto = new LeagueGraphQLDto();
        dto.setId(id);
        return dto;
    }
}
