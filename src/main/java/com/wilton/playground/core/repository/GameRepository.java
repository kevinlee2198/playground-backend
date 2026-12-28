package com.wilton.playground.core.repository;

import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameOrigin;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

public interface GameRepository extends JpaRepository<Game, Long>, JpaSpecificationExecutor<Game> {
    /**
     * Loads the game holding a {@code FOR NO KEY UPDATE} row lock (Hibernate's PostgreSQL
     * {@code PESSIMISTIC_WRITE}) until the transaction ends. It excludes other writers of the row but not the
     * {@code FOR KEY SHARE} that child-row FK checks take, so inserts referencing the game are not blocked.
     *
     * <p>Transactions that write a {@code game} row load it here first, and so do those that decide on
     * {@code game_status} before they write rosters, scores, results or invitations; several games go through
     * {@link #findWithLockByIdInOrderByIdAsc}. Statistic saves take the share lock instead (below). Adding a media link
     * and asking for and confirming an upload take no game lock: they decide on the {@code game_status} of a plain read.
     * Sending a reminder of a game takes it, so that a move to another day never misses the mark of a reminder that is
     * just being sent. Transactions that load the game here include {@code deleteGame}, which locks
     * before its cascade deletes the child rows, and changes of the owner or the editors, which write no {@code game}
     * row but decide on the members the lock protects. Sending game invitations takes it too, so that two
     * senders never insert invitations to one game at the same time. Roster writers (adds through
     * {@code UserRosterCommands}, guests added to a team, member removal, team and individual
     * deletes) and score writers take this lock before loading any team instance or participant. The mutations
     * on game participants, a league's result report and its roster refresh authorize on scalar rows before taking it, so
     * that a caller without rights does not wait for a game, and again after it, with the caller's roles read again
     * ({@code PlaygroundPrincipal.getAttribute} keeps none in a transaction that can write). The other league writes of
     * a game (confirming, disputing and voiding a result, forfeiting) and the changes of the game itself,
     * its score included, authorize only after it. In the core, writers of one game come here through
     * {@code GameWriteGate.lockForWrite}, which locks the parent first, except the three steps of
     * {@code GameLifecycleService} for a confirmed result, a voided one and a forfeit, whose caller holds the league.
     * The methods of {@code GameParticipantService} that create a team or an individual participant take the
     * {@code LockedGame} it returns.
     * An add to a team takes the parent lock, then the game and then the team, before any admission read; the
     * service repeats the three in the same transaction. {@code deleteSeason} locks league →
     * season → games (id order), and then the season's {@code league_team} rows and their rosters, which its delete
     * cascades to. A league archive locks league → games (id order) → seasons, the inverse of
     * {@code deleteSeason}'s season → games; that is safe because {@code deleteSeason} takes the league share lock
     * first. A group archive locks group → active series (id order) → games (id order), and leaving a group locks
     * group (share) → every series of the group (id order) → games (id order). A change of a series locks group (share)
     * → the series → its games ahead (id order), if its place changes → answers to its dates. Waits are bounded by
     * {@code lock_timeout} (10 s, Hikari {@code connection-init-sql}) and fail with
     * {@code PessimisticLockingFailureException}. Never add a {@code jakarta.persistence.lock.timeout} hint of 0: that
     * renders {@code NOWAIT}, so a contended lock fails at once instead of waiting.
     *
     * <p>Lock order: parent (league or group, share) → game_series (group side) → season ({@code deleteSeason} only) →
     * game (ascending id when several) → game_member → game_result → team_instance → team members and guests →
     * individual_participant → occurrence_rsvp rows of the game → score rows ({@code points_score},
     * {@code sets_score}, {@code tennis_score} and their sets) → stats rows → game_tag / game_self_removal /
     * game_add_notice → game_invitation → game_media → membership of the league or group → chat_room
     * (that of a league or group at commit) → chat_room_member → game_revision (last, at commit, ascending id,
     * {@link #raiseRevisions}).
     * A score save locks the game's sides (ascending id) before loading them.
     * A delete of teams locks their {@code team_instance} rows the same way; the rows of the teams' members and
     * guests go after them, with the teams. A delete of individual participants locks their rows (ascending id).
     * {@code deleteGame} locks these rows right after the game, before its cascade loads them: team_instance →
     * individual_participant → game_invitation → game_media, each in ascending id order. The rows of team members and
     * guests and of {@code game_member} go after them, with the cascade. Accepting, declining and cancelling a game
     * invitation lock only its {@code game_invitation} row before {@code game_revision}. Deleting a media item locks
     * its {@code game_media} row before {@code game_revision}; the delete of an upload takes its
     * {@code resource_metadata} row in between. Withdrawing from an occurrence and leaving a group lock the game and
     * then its {@code individual_participant} rows (ascending id) before they load that game's
     * {@code occurrence_rsvp} rows, which a delete of the game or of an individual participant updates through their
     * foreign keys. On a game with teams, both lock the person's team only after these rows; that is safe because
     * everything that locks a team locks its game first. Leaving a group deletes the {@code occurrence_rsvp} rows that
     * have no game last, so that it also finds those whose game was deleted while it waited.
     *
     * <p>Statistic saves: parent (share) → game ({@code FOR SHARE}, ascending id,
     * {@link #findWithShareLockByIdInOrderByIdAsc}) → stats rows (advisory row locks before the rows) →
     * stats_save_request (its own row, then the old rows it deletes with {@code SKIP LOCKED}) → game_revision (last,
     * as above; a save that only changes statistics does not raise it). The request row's foreign key check takes
     * {@code FOR KEY SHARE} on the saver's {@code playground_user} row, after the stats rows. Nothing deletes accounts
     * yet; an account delete must lock the person's stats rows before the {@code playground_user} row.
     * {@code game_revision} is last except for one lock: a game's first raise inserts its row, and the foreign key
     * check then takes {@code FOR KEY SHARE} on the {@code game} row, which only a delete of the game blocks.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Game> findWithLockById(Long id);

    /**
     * Locks several games in ascending id order (Postgres takes row locks in ORDER BY order), so transactions
     * locking overlapping sets cannot deadlock. Pass a non-empty collection.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<Game> findWithLockByIdInOrderByIdAsc(Collection<Long> ids);

    /**
     * Locks the season's games like {@link #findWithLockByIdInOrderByIdAsc}. A game can still be put into the season
     * after the read unless the caller holds a lock on the season row that stops it.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<Game> findWithLockBySeasonIdOrderByIdAsc(Long seasonId);

    /**
     * Locks several games {@code FOR SHARE} in ascending id order, for writers that must not run while a roster write
     * holds the game lock but may run together. Pass a non-empty collection.
     */
    @Lock(LockModeType.PESSIMISTIC_READ)
    List<Game> findWithShareLockByIdInOrderByIdAsc(Collection<Long> ids);

    /**
     * Raises the revision of each game by one, locking the {@code game_revision} rows in ascending game id order until
     * the transaction ends, so two transactions that raise one game's revision commit in the order of their revisions.
     * A game's first raise also takes {@code FOR KEY SHARE} on its {@code game} row (the foreign key check). Pending
     * entity changes are flushed first, so that this can be the transaction's last statement. Pass distinct ids.
     *
     * @return each game's new revision; a {@code Game} loaded earlier in the transaction still has the one it was read
     *     with
     */
    @Transactional(propagation = Propagation.MANDATORY)
    @Query(
            value = "INSERT INTO game_revision (game_id, revision)"
                    + " SELECT id, 1 FROM unnest(cast(:ids AS bigint[])) AS id ORDER BY id"
                    + " ON CONFLICT (game_id) DO UPDATE SET revision = game_revision.revision + 1"
                    + " RETURNING game_id AS \"gameId\", revision",
            nativeQuery = true)
    List<GameRevisionRow> raiseRevisions(@Param("ids") Long[] ids);

    /**
     * The game's league id, read without a lock and without loading the entity, so a caller can take the league
     * lock before {@link #findWithLockById}. Empty for a missing or non-league game. {@code league_id} is written
     * only at insert.
     */
    @Query("select g.leagueId from Game g where g.id = :id")
    Optional<Long> findLeagueIdById(@Param("id") Long id);

    @Query("select g.id as id, g.leagueId as leagueId, g.groupId as groupId from Game g where g.id in :ids")
    List<GameParentRow> findParentsByIdIn(@Param("ids") Collection<Long> ids);

    @Query("select g.id as id, g.gameStatus as gameStatus, g.visibility as visibility, g.leagueId as leagueId,"
            + " g.groupId as groupId, g.resultRecordedAt as resultRecordedAt from Game g where g.id in :ids")
    List<GameAuthRow> findAuthRowsByIdIn(@Param("ids") Collection<Long> ids);

    @Query(
            value = "SELECT gm.game_id FROM game_member gm WHERE gm.game_id IN (:ids) AND gm.user_id = :userId"
                    + " UNION SELECT ti.game_id FROM team_instance ti"
                    + " JOIN team_instance_members tim ON tim.team_instance_id = ti.id"
                    + " WHERE ti.game_id IN (:ids) AND tim.user_id = :userId"
                    + " UNION SELECT ip.game_id FROM individual_participant ip"
                    + " WHERE ip.game_id IN (:ids) AND ip.user_id = :userId",
            nativeQuery = true)
    List<Long> findMemberGameIds(@Param("ids") Collection<Long> ids, @Param("userId") Long userId);

    @Query("select g.id as id, g.shareToken as shareToken from Game g where g.id in :ids and g.shareToken is not null"
            + " and g.visibility = com.wilton.playground.common.shared.GameVisibility.PUBLIC")
    List<GameShareTokenRow> findPublicShareTokenRowsByIdIn(@Param("ids") Collection<Long> ids);

    @Query("select g.id as id, g.gameStatus as gameStatus, g.startDate as startDate, g.endDate as endDate,"
            + " g.startedAt as startedAt, g.place as place from Game g where g.id in :ids")
    List<GamePlaceRow> findPlaceRowsByIdIn(@Param("ids") Collection<Long> ids);

    @Modifying
    @Query(value = "UPDATE game SET share_token = :token WHERE id = :id", nativeQuery = true)
    void rotateShareToken(@Param("id") Long id, @Param("token") String token);

    @Query("select g.id from Game g where g.shareToken in :tokens"
            + " and g.origin = com.wilton.playground.core.domain.GameOrigin.LOGGED")
    List<Long> findLinkedGameIds(@Param("tokens") Collection<String> tokens);

    @Query("select g.id from Game g where g.groupId = :groupId and g.gameStatus = :status and g.startDate > :after"
            + " order by g.id")
    List<Long> findIdsByGroupIdAndGameStatusAndStartDateAfter(
            @Param("groupId") Long groupId, @Param("status") GameStatus status, @Param("after") Instant after);

    @Query("select g.id from Game g where g.sourceSeriesId = :seriesId and g.gameStatus = :status"
            + " and g.startDate > :after order by g.id")
    List<Long> findIdsBySourceSeriesIdAndGameStatusAndStartDateAfter(
            @Param("seriesId") Long seriesId, @Param("status") GameStatus status, @Param("after") Instant after);

    Window<Game> findByIdIn(Set<Long> ids, ScrollPosition position, Limit limit, Sort sort);

    Window<Game> findByGroupId(Long groupId, ScrollPosition position, Limit limit, Sort sort);

    Window<Game> findByGroupIdAndGameStatus(
            Long groupId, GameStatus gameStatus, ScrollPosition position, Limit limit, Sort sort);

    Optional<Game> findBySourceSeriesIdAndSourceOccurrenceDate(Long sourceSeriesId, LocalDate sourceOccurrenceDate);

    /** Locks the occurrence's game like {@link #findWithLockById}. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Game> findWithLockBySourceSeriesIdAndSourceOccurrenceDate(
            Long sourceSeriesId, LocalDate sourceOccurrenceDate);

    List<Game> findBySourceSeriesIdAndSourceOccurrenceDateIn(
            Long sourceSeriesId, Collection<LocalDate> sourceOccurrenceDates);

    List<Game> findBySourceSeriesIdIsNotNullAndGameStatusAndStartDateGreaterThanAndStartDateLessThanEqual(
            GameStatus gameStatus, Instant after, Instant atOrBefore);

    List<Game> findByLeagueIdIsNotNullAndGameStatusAndStartDateGreaterThanAndStartDateLessThanEqual(
            GameStatus gameStatus, Instant after, Instant atOrBefore);

    List<Game> findByGroupIdAndStartDateBetweenOrderByStartDateAscIdAsc(Long groupId, Instant from, Instant to);

    Optional<Game> findByCreatedByAndCreateRequestId(Long createdBy, UUID createRequestId);

    Optional<Game> findByResultRecordedByIdAndRecordRequestId(Long resultRecordedById, UUID recordRequestId);

    @Query("select count(*) from Game g where g.resultRecordedById = :resultRecordedById and g.origin = :origin"
            + " and g.resultRecordedAt > :after")
    long countByResultRecordedByIdAndOriginAndResultRecordedAtAfter(
            @Param("resultRecordedById") Long resultRecordedById,
            @Param("origin") GameOrigin origin,
            @Param("after") Instant after);
}
