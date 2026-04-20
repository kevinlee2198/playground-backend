package com.wilton.playground.league.shared.controller.converter;

import com.wilton.playground.league.shared.controller.dto.CreateInviteLinkInputGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.OwnerRefInputGraphQLDto;
import com.wilton.playground.league.shared.service.dto.CreateInviteLinkRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class CreateInviteLinkInputGraphQLDtoToCreateInviteLinkRequest
        implements Converter<CreateInviteLinkInputGraphQLDto, CreateInviteLinkRequest> {

    @Override
    public @Nullable CreateInviteLinkRequest convert(CreateInviteLinkInputGraphQLDto source) {
        OwnerRefInputGraphQLDto owner = source.owner();
        return new CreateInviteLinkRequest(owner.ownerType(), owner.ownerId(), source.maxUses(), source.expiresAt());
    }
}
