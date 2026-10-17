package com.wilton.playground.league.shared.controller.converter;

import com.wilton.playground.league.shared.controller.dto.InvitationGraphQLDto;
import com.wilton.playground.league.shared.domain.Invitation;
import com.wilton.playground.league.shared.domain.InvitationStatus;
import java.time.Instant;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

/**
 * A {@code SENT} invitation past {@code expiresAt} reads as {@code EXPIRED} right away; the hourly
 * {@code InvitationExpirySweepJob} persists the status later. Same clock as the service's
 * expiry checks.
 */
public class InvitationToInvitationGraphQLDto implements Converter<Invitation, InvitationGraphQLDto> {

    @Override
    public @Nullable InvitationGraphQLDto convert(Invitation source) {
        InvitationStatus status = source.getStatus() == InvitationStatus.SENT
                        && source.getExpiresAt() != null
                        && source.getExpiresAt().isBefore(Instant.now())
                ? InvitationStatus.EXPIRED
                : source.getStatus();
        return new InvitationGraphQLDto(
                source.getId(),
                source.getOwnerType(),
                source.getOwnerId(),
                source.getEmail(),
                source.getInviteeUserId(),
                source.getInvitedById(),
                source.getRole(),
                status,
                source.getAcceptedByUserId(),
                source.getExpiresAt(),
                source.getSentAt(),
                source.getLastEventAt());
    }
}
