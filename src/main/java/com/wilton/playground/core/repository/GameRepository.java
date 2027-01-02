package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.ComingGames;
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
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

public interface GameRepository extends JpaRepository<Game, Long>, JpaSpecificationExecutor<Game> {

    String HAS_A_PLACE = "exists (select 1 from GameAthlete a where a.game = g and a.person.userId = :userId)";

    /**
     * Loads the game holding a {@code FOR NO KEY UPDATE} row lock (Hibernate's PostgreSQL
     * {@code PESSIMISTIC_WRITE}) until the transaction ends. It excludes other writers of the row but not the
     * {@code FOR KEY SHARE} that child-row FK checks take, so inserts referencing the game are not blocked.
     *
     * <p>Transactions that write a {@code game} row load it here first, and so do those that decide on
     * {@code game_status} before they write rosters, scores, results or invitations; several games go through
     * {@link #findWithLockByIdInOrderByIdAsc}. Statistic saves take the share lock instead (below). Adding a media link
     * and asking for and confirming an upload take no game lock: they decide on a plain read of its status and result.
     * Asking and reminding the people of a game takes the share lock alone and then writes the game's rows in
     * {@code game_reminder_sent}, so that a move to another day never misses the mark of a reminder that is just being
     * sent, and nobody is asked for a place that is just being taken. Transactions that load the game here include
     * {@code deleteGame}, which locks before its cascade deletes the child rows, and changes of the owner or the
     * editors, which write no {@code game} row but decide on the members the lock protects. Inviting to a game and
     * taking an invitation back take it too, so that two senders never invite one person twice, and nobody loses a
     * place that they are just accepting. Roster writers (adds through {@code UserRosterCommands}, moves and removals of
     * athletes, deletes of a side, the league's changes of a team's players through {@code GameCommands}), answers to a
     * game, so that two people never get its last place, and score writers take this lock before loading any side. The
     * mutations of a game's sides and a report of a league game's result authorize on scalar rows before taking it, so
     * that a caller without rights does not wait for a game, and again after it, with the caller's roles read again
     * ({@code PlaygroundPrincipal.getAttribute} keeps none in a transaction that can write). The other acts on a result
     * ({@code GameResults}) and the changes of the game itself, its score included, authorize only after it. Writers of
     * one game in the core, and the league's changes of a team's players, which lock all games of the team that may
     * still change (id order), come here through {@code GameWriteGate.lockForWrite}, which locks the parent first.
     * {@code game_change} takes no lock: its lines are only inserted, after everything they tell of.
     * The methods of {@code GameSideService} that add a side or an athlete and {@code GameCommands.put}
     * take the {@code LockedGame} it returns. An add to a team locks the side after the game, before it counts the
     * athletes there. {@code deleteSeason} locks league (share) →
     * season ({@code FOR UPDATE}) → the season's games (id order), deletes these like {@code deleteGame}, and then
     * takes the season's {@code league_team} rows and their rosters, which its delete cascades to. Scheduling a league
     * game takes league (share) → season ({@code FOR KEY SHARE}) before it inserts the game, so it waits for a
     * {@code deleteSeason} of that season. Publishing a schedule and taking one back take league (share) → season
     * ({@code FOR UPDATE}), so that the second of two organizers finds what the first made; publishing then inserts
     * games nobody else can lock yet, and the league's lock keeps a typed name on a team from being given to an account
     * meanwhile. Taking back locks the games (id order) and deletes them like {@code deleteSeason}. Cancelling or
     * moving several games of a season takes the same two locks, and then the games (id order). Writing a side of a
     * league game takes {@code FOR KEY SHARE} on its {@code league_team} row, also after the game. A league archive locks
     * league → games (id order) → seasons, the inverse of {@code deleteSeason}'s season → games; that is
     * safe because {@code deleteSeason} takes the league share lock first. A group archive locks
     * group → active series (id order) → games (id order); leaving a group locks group → the person's rows in
     * {@code series_regular} → their games ahead (id order), and no series: nobody
     * changes one without the share lock on its group. Closing an account takes no lock on a group: in one transaction
     * for each series it locks the series → the person's row in {@code series_regular}, and in a last one it leaves the
     * games ahead (id order). Whoever becomes a regular of a series locks group (share) → the
     * series → their row in {@code series_regular} → the series' coming games (id order). A change of a series locks
     * group (share) → the series → its games ahead (id order), if a value of its games or its last day changes. A new
     * time zone of a group locks group → its series without a zone of their own (id order), and after each one its games
     * ahead (id order). Waits are bounded by
     * {@code lock_timeout} (10 s, Hikari {@code connection-init-sql}) and fail with
     * {@code PessimisticLockingFailureException}. Never add a {@code jakarta.persistence.lock.timeout} hint of 0: that
     * renders {@code NOWAIT}, so a contended lock fails at once instead of waiting.
     *
     * <p>Lock order: community (the row that every league, group and parent lock named here takes: share, or at once
     * the stronger lock of an edit, an archive or a change of who belongs to it) → game_series (group side) →
     * series_regular → season (whoever changes it) → game (ascending id when several) → game_member → game_result →
     * game_side (ascending id) →
     * person ({@code FOR KEY SHARE} of whoever is added; {@code FOR SHARE}, ascending id, of a guest who is used again, so
     * that nobody is given that guest's account between the comparison by account and the commit) → game_athlete
     * (ascending id) → score rows ({@code points_score}, {@code sets_score}, {@code tennis_score} and their
     * sets) → stats rows → game_tag / game_self_removal / game_add_notice → game_media →
     * membership of the league or group → chat_room (that of a league or group at commit) →
     * chat_room_member → game_revision (last, at commit, ascending id, {@link #raiseRevisions}).
     * A score save and a move of an athlete lock the game's sides (ascending id) before loading them.
     * {@code logGame} locks the guests before it inserts its game, which nobody else can lock before it commits.
     * {@code addPlayedLeagueGame} holds the league and the season in share mode when it inserts its game, and then goes
     * on as a report of its result.
     * A delete of a side locks its {@code game_side} row; its {@code game_athlete} rows go after it.
     * {@code GameCommands.deleteGames}, for {@code deleteGame}, {@code deleteSeason} and {@code endGameSeries}, locks these rows of all its
     * games before it deletes the games: game_side → game_media, each in ascending id order. The rows
     * of {@code game_athlete}, of {@code game_member} and of the other tables go after them, with the database's
     * cascade, and the {@code resource_metadata} rows of the confirmed uploads last. Deleting a media item
     * locks its {@code game_media} row before {@code game_revision}; the delete of an upload takes its
     * {@code resource_metadata} row in between.
     *
     * <p>Reports: game or game_media ({@code FOR SHARE}) → report_case. A report locks one thing and its case and no
     * other row named here. The delete of a game or a media item takes the case with it, when the database empties the
     * case's reference, and {@code resource_metadata} after it.
     *
     * <p>Statistic saves: parent (share) → game ({@code FOR SHARE}, ascending id,
     * {@link #findWithShareLockByIdInOrderByIdAsc}) → stats rows (advisory locks, one for each category and
     * {@code game_athlete} row, before the rows; the foreign key check of a new row takes {@code FOR KEY SHARE} on its
     * {@code game_athlete} row, which cannot go or move while the game is locked) →
     * stats_save_request (its own row, then the old rows it deletes with {@code SKIP LOCKED}) → game_revision (last,
     * as above; a save that only changes statistics does not raise it). The request row's foreign key check takes
     * {@code FOR KEY SHARE} on the saver's {@code playground_user} row, after the stats rows.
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
     * lock before {@link #findWithLockById}. Empty for a missing or non-league game. A game's season is
     * written only at insert, and a season never changes its league.
     */
    @Query("select g.leagueId from Game g where g.id = :id")
    Optional<Long> findLeagueIdById(@Param("id") Long id);

    @Query("select g.id as id, g.leagueId as leagueId, g.groupId as groupId from Game g where g.id in :ids")
    List<GameParentRow> findParentsByIdIn(@Param("ids") Collection<Long> ids);

    @Query("select g.id as id, g.audience as audience, g.leagueId as leagueId, g.groupId as groupId,"
            + " g.resultRecordedAt as resultRecordedAt, g.shareToken as shareToken,"
            + " r.confirmedAt is not null as resultConfirmed"
            + " from Game g left join GameResult r on r.id = g.id where g.id in :ids")
    List<GameAuthRow> findAuthRowsByIdIn(@Param("ids") Collection<Long> ids);

    @Query("select g.id from Game g where g.id in :ids"
            + " and g.visibility = com.wilton.playground.common.shared.GameVisibility.LINK"
            + " and g.origin = com.wilton.playground.core.domain.GameOrigin.PLANNED")
    Set<Long> findIdsPlannedForTheLinkAmong(@Param("ids") Collection<Long> ids);

    @Query("select g.id as id, g.gameStatus as gameStatus, g.startDate as startDate, g.endDate as endDate,"
            + " g.startedAt as startedAt, g.place as place from Game g where g.id in :ids")
    List<GamePlaceRow> findPlaceRowsByIdIn(@Param("ids") Collection<Long> ids);

    @Query("select g.id from Game g where g.shareToken in :tokens")
    List<Long> findLinkedGameIds(@Param("tokens") Collection<String> tokens);

    @Query("select g.id from Game g where g.groupId = :groupId and " + ComingGames.JPQL + " order by g.id")
    List<Long> findComingIdsByGroupId(@Param("groupId") Long groupId, @Param("now") Instant now);

    @Query("select g.id from Game g where g.sourceSeriesId = :seriesId and " + ComingGames.JPQL + " order by g.id")
    List<Long> findComingIdsBySourceSeriesId(@Param("seriesId") Long seriesId, @Param("now") Instant now);

    @Query("select g.id from Game g where g.sourceSeriesId = :seriesId and " + ComingGames.JPQL_OR_CANCELLED
            + " order by g.id")
    List<Long> findComingOrCancelledIdsBySourceSeriesId(@Param("seriesId") Long seriesId, @Param("now") Instant now);

    @Query("select g.id from Game g where g.groupId = :groupId and " + ComingGames.JPQL_OR_CANCELLED + " and "
            + HAS_A_PLACE + " order by g.id")
    List<Long> findComingOrCancelledIdsOfPersonByGroupId(
            @Param("groupId") Long groupId, @Param("userId") Long userId, @Param("now") Instant now);

    @Query("select g.id from GameAthlete a join a.game g where g.groupId = :groupId and a.person.id = :personId and "
            + ComingGames.JPQL_OR_CANCELLED + " order by g.id")
    List<Long> findComingOrCancelledIdsOfTypedNameByGroupId(
            @Param("groupId") Long groupId, @Param("personId") Long personId, @Param("now") Instant now);

    @Query("select g.id from Game g where " + ComingGames.JPQL_OR_CANCELLED + " and " + HAS_A_PLACE + " order by g.id")
    List<Long> findComingOrCancelledIdsOfPerson(@Param("userId") Long userId, @Param("now") Instant now);

    @Query("select g.id from GameSide s join s.game g where s.leagueTeamId = :leagueTeamId and "
            + ComingGames.JPQL_OR_CANCELLED + " order by g.id")
    List<Long> findComingOrCancelledIdsByLeagueTeamId(
            @Param("leagueTeamId") Long leagueTeamId, @Param("now") Instant now);

    @Query("select distinct g.id from GameAthlete a join a.game g where g.leagueId = :leagueId and "
            + ComingGames.JPQL_OR_CANCELLED
            + " and (a.person.id = :personId or a.person.userId = :userId) order by g.id")
    List<Long> findComingOrCancelledIdsOfPersonByLeagueId(
            @Param("leagueId") Long leagueId,
            @Param("personId") Long personId,
            @Param("userId") Long userId,
            @Param("now") Instant now);

    @Query("select a.game.id from GameAthlete a where a.person.id = :personId order by a.game.id")
    List<Long> findIdsByPersonId(@Param("personId") Long personId);

    @Query("""
            select g.id from Game g where g.id in :ids and (
                exists (select 1 from GameResult result where result.id = g.id
                    and (g.gameStatus <> com.wilton.playground.common.shared.GameStatus.SCHEDULED
                        or result.reportedAt is not null or result.confirmedAt is not null
                        or result.stated is not null))
                or exists (select 1 from PointsScore points where points.side.game = g)
                or exists (select 1 from SetsScore sets where sets.side.game = g)
                or exists (select 1 from TennisScore tennis where tennis.side.game = g))""")
    Set<Long> findIdsWithAResultOrAScoreAmong(@Param("ids") Collection<Long> ids);

    Window<Game> findByIdIn(Set<Long> ids, ScrollPosition position, Limit limit, Sort sort);

    Optional<Game> findBySourceSeriesIdAndSourceOccurrenceDate(Long sourceSeriesId, LocalDate sourceOccurrenceDate);

    List<GameSourceDateRow> findBySourceSeriesIdInAndSourceOccurrenceDateGreaterThanEqual(
            Collection<Long> sourceSeriesIds, LocalDate from);

    List<Game> findBySourceSeriesIdInAndStartDateAfterOrderByStartDateAscIdAsc(
            Collection<Long> sourceSeriesIds, Instant after);

    List<Game> findByGroupIdAndStartDateBetweenOrderByStartDateAscIdAsc(Long groupId, Instant from, Instant to);

    Optional<Game> findByCreatedByAndCreateRequestId(Long createdBy, UUID createRequestId);

    Optional<Game> findByResultRecordedByIdAndRecordRequestId(Long resultRecordedById, UUID recordRequestId);

    @Query("select count(*) from Game g where g.resultRecordedById = :resultRecordedById and g.origin = :origin"
            + " and g.resultRecordedAt > :after and not exists (select 1 from GameResult r where r.id = g.id"
            + " and g.seasonId is not null and r.confirmedById = g.resultRecordedById)")
    long countByResultRecordedByIdAndOriginAndResultRecordedAtAfter(
            @Param("resultRecordedById") Long resultRecordedById,
            @Param("origin") GameOrigin origin,
            @Param("after") Instant after);
}
