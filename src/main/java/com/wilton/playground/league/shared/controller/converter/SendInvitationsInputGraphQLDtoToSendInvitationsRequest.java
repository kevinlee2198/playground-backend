package com.wilton.playground.league.shared.controller.converter;

import com.wilton.playground.league.shared.controller.dto.InvitationRecipientInputGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.OwnerRefInputGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.SendInvitationsInputGraphQLDto;
import com.wilton.playground.league.shared.domain.MembershipRole;
import com.wilton.playground.league.shared.service.dto.InvitationRecipient;
import com.wilton.playground.league.shared.service.dto.SendInvitationsRequest;
import java.util.List;
import java.util.Objects;
import org.springframework.core.convert.converter.Converter;

public class SendInvitationsInputGraphQLDtoToSendInvitationsRequest
        implements Converter<SendInvitationsInputGraphQLDto, SendInvitationsRequest> {

    @Override
    public SendInvitationsRequest convert(SendInvitationsInputGraphQLDto source) {
        OwnerRefInputGraphQLDto owner = source.owner();
        List<InvitationRecipient> recipients = source.recipients().stream()
                .map(SendInvitationsInputGraphQLDtoToSendInvitationsRequest::toRecipient)
                .toList();
        MembershipRole role = Objects.requireNonNullElse(source.role(), MembershipRole.MEMBER);
        return new SendInvitationsRequest(owner.ownerType(), owner.ownerId(), recipients, role);
    }

    private static InvitationRecipient toRecipient(InvitationRecipientInputGraphQLDto dto) {
        return new InvitationRecipient(dto.userId(), dto.email());
    }
}
