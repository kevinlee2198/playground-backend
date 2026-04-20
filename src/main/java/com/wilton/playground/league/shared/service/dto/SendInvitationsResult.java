package com.wilton.playground.league.shared.service.dto;

import com.wilton.playground.league.shared.domain.Invitation;
import java.util.List;

/**
 * Result of a batch {@code sendInvitations} call.
 *
 * @param invitations persisted {@link Invitation} rows (post-dedupe)
 * @param skippedDuplicateKeys recipient keys ({@code user:123} / {@code email:foo@bar.com}) that
 *     were collapsed because they appeared more than once in the input batch
 */
public record SendInvitationsResult(List<Invitation> invitations, List<String> skippedDuplicateKeys) {}
