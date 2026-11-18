package com.wilton.playground.league.competition.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueRole;
import com.wilton.playground.league.competition.service.dto.ArchivedLeague;
import com.wilton.playground.league.competition.service.dto.CreateLeagueRequest;
import com.wilton.playground.league.competition.service.dto.LeagueArchivePreview;
import com.wilton.playground.league.competition.service.dto.UpdateLeagueRequest;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Window;

public interface LeagueService {

    /**
     * Atomic creation: League row inserted → LeagueChatRoom provisioned → creator added as
     * league admin and chat-room admin → {@code LeagueCreatedEvent} published. Any step
     * failing rolls the whole transaction back. Refused with {@code OrganizationArchivedException} when the
     * Organization is archived, after the create check and before anything is saved.
     */
    League createLeague(CreateLeagueRequest request, PlaygroundPrincipal principal);

    /**
     * Refused with {@code LeagueArchivedException} once archived, after the read and update checks and
     * before the version check.
     */
    League updateLeague(UpdateLeagueRequest request, PlaygroundPrincipal principal);

    /**
     * Archives the league and, in the same transaction, revokes its pending invitations and active invite links and
     * cancels its upcoming games: every SCHEDULED game starting after the archive's instant, whether or not a result
     * was reported on it ({@code GameResultRepository.ARCHIVE_CANCELS}), and completes its ACTIVE seasons, publishing
     * no season event. The cancels notify nobody per game. An already archived league is returned unchanged, with
     * nothing revoked, cancelled or completed and a count of 0.
     */
    ArchivedLeague archiveLeague(Long leagueId, PlaygroundPrincipal principal);

    /**
     * Resolves by numeric id or by {@code orgSlug/leagueSlug}. Empty unless Cerbos allows the
     * principal to {@code read} the league (PUBLIC → anyone; UNLISTED → members + org admins),
     * so a hidden league is indistinguishable from a missing one.
     */
    Optional<League> resolveByIdOrSlug(String idOrSlug, PlaygroundPrincipal principal);

    League requireById(Long leagueId);

    /**
     * Unchecked batch lookup — only for callers whose source the viewer could already read
     * (e.g. {@code LeagueMembership.league}). Entry points from outside a league use
     * {@link #findReadableByIds}.
     */
    List<League> findAllByIds(Collection<Long> leagueIds);

    /** Batch lookup filtered by a Cerbos {@code read} check per league. */
    List<League> findReadableByIds(Collection<Long> leagueIds, PlaygroundPrincipal principal);

    /**
     * The subset of {@code leagueIds} the principal may {@code read}, decided by one batched Cerbos
     * call. A {@code null} principal is checked as anonymous. Unknown ids are omitted.
     */
    Set<Long> readableLeagueIds(Set<Long> leagueIds, PlaygroundPrincipal principal);

    /**
     * The subset of {@code leagueIds} the principal may {@code update} (league ADMIN or admin of the
     * owning organization), decided by one batched Cerbos call. Anonymous or {@code null} principals
     * get an empty set without a call.
     */
    Set<Long> administrableLeagueIds(Set<Long> leagueIds, PlaygroundPrincipal principal);

    /**
     * An entry for each ACTIVE league the principal may archive; none for an anonymous principal. Unlocked and
     * advisory: archiveLeague decides again under its locks.
     */
    Map<Long, LeagueArchivePreview> archivePreviews(Set<Long> leagueIds, PlaygroundPrincipal principal);

    /** Discovery — PUBLIC + ACTIVE leagues, optionally filtered by name or sport. */
    Window<League> searchPublicLeagues(String nameContains, SportType sportType, Scrollable scrollable);

    /** The org's ACTIVE leagues the principal may read: PUBLIC, ones they belong to, or all for an org admin. */
    Window<League> findByOrganization(Long organizationId, PlaygroundPrincipal principal, Scrollable scrollable);

    /** Leagues where the current principal has an active membership. */
    Window<League> findMyLeagues(PlaygroundPrincipal principal, LeagueRole role, Scrollable scrollable);
}
