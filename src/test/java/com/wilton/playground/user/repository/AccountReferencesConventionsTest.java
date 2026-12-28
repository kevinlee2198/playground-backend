package com.wilton.playground.user.repository;

import static com.wilton.playground.user.repository.AccountReferencesConventionsTest.WhenTheAccountIsDeleted.GOES_WITH_THE_ACCOUNT;
import static com.wilton.playground.user.repository.AccountReferencesConventionsTest.WhenTheAccountIsDeleted.STAYS_AND_KEEPS_THE_ACCOUNT;
import static com.wilton.playground.user.repository.AccountReferencesConventionsTest.WhenTheAccountIsDeleted.STAYS_WITHOUT_THE_ACCOUNT;
import static java.util.Map.entry;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

@Tag("conventions")
class AccountReferencesConventionsTest extends AbstractDataJpaTest {

    private static final Map<String, WhenTheAccountIsDeleted> STATED_RULES = Map.ofEntries(
            entry("baseball_batting_stats.user_id", GOES_WITH_THE_ACCOUNT),
            entry("baseball_fielding_stats.user_id", GOES_WITH_THE_ACCOUNT),
            entry("baseball_pitching_stats.user_id", GOES_WITH_THE_ACCOUNT),
            entry("basketball_stats.user_id", GOES_WITH_THE_ACCOUNT),
            entry("casual_group.created_by_id", STAYS_AND_KEEPS_THE_ACCOUNT),
            entry("chat_message.sender_id", STAYS_AND_KEEPS_THE_ACCOUNT),
            entry("chat_room_member.user_id", GOES_WITH_THE_ACCOUNT),
            entry("follow.follower_id", GOES_WITH_THE_ACCOUNT),
            entry("follow.following_id", GOES_WITH_THE_ACCOUNT),
            entry("follow_request.requester_id", GOES_WITH_THE_ACCOUNT),
            entry("follow_request.target_id", GOES_WITH_THE_ACCOUNT),
            entry("football_defensive_stats.user_id", GOES_WITH_THE_ACCOUNT),
            entry("football_offensive_stats.user_id", GOES_WITH_THE_ACCOUNT),
            entry("football_special_teams_stats.user_id", GOES_WITH_THE_ACCOUNT),
            entry("game.result_recorded_by_id", STAYS_WITHOUT_THE_ACCOUNT),
            entry("game_add_notice.user_id", GOES_WITH_THE_ACCOUNT),
            entry("game_invitation.invitee_id", GOES_WITH_THE_ACCOUNT),
            entry("game_invitation.inviter_id", GOES_WITH_THE_ACCOUNT),
            entry("game_media.user_id", GOES_WITH_THE_ACCOUNT),
            entry("game_member.user_id", GOES_WITH_THE_ACCOUNT),
            entry("game_result.confirmed_by_id", STAYS_AND_KEEPS_THE_ACCOUNT),
            entry("game_result.reported_by_id", STAYS_AND_KEEPS_THE_ACCOUNT),
            entry("game_result_audit.actor_id", STAYS_AND_KEEPS_THE_ACCOUNT),
            entry("game_self_removal.user_id", GOES_WITH_THE_ACCOUNT),
            entry("game_tag.tagged_by_id", STAYS_WITHOUT_THE_ACCOUNT),
            entry("game_tag.user_id", GOES_WITH_THE_ACCOUNT),
            entry("group_membership.invited_by_id", STAYS_AND_KEEPS_THE_ACCOUNT),
            entry("group_membership.user_id", STAYS_AND_KEEPS_THE_ACCOUNT),
            entry("group_player.user_id", STAYS_AND_KEEPS_THE_ACCOUNT),
            entry("guest_participant.added_by_user_id", GOES_WITH_THE_ACCOUNT),
            entry("individual_participant.user_id", GOES_WITH_THE_ACCOUNT),
            entry("invitation.accepted_by_user_id", STAYS_AND_KEEPS_THE_ACCOUNT),
            entry("invitation.invited_by_id", STAYS_AND_KEEPS_THE_ACCOUNT),
            entry("invitation.invitee_user_id", STAYS_AND_KEEPS_THE_ACCOUNT),
            entry("invite_link.created_by_id", STAYS_AND_KEEPS_THE_ACCOUNT),
            entry("invite_link.revoked_by_id", STAYS_AND_KEEPS_THE_ACCOUNT),
            entry("invite_link_redemption.user_id", STAYS_AND_KEEPS_THE_ACCOUNT),
            entry("league.created_by_id", STAYS_AND_KEEPS_THE_ACCOUNT),
            entry("league_membership.invited_by_id", STAYS_AND_KEEPS_THE_ACCOUNT),
            entry("league_membership.user_id", STAYS_AND_KEEPS_THE_ACCOUNT),
            entry("league_player.user_id", STAYS_AND_KEEPS_THE_ACCOUNT),
            entry("league_team.captain_user_id", STAYS_AND_KEEPS_THE_ACCOUNT),
            entry("notification.user_id", GOES_WITH_THE_ACCOUNT),
            entry("occurrence_rsvp.user_id", STAYS_AND_KEEPS_THE_ACCOUNT),
            entry("organization.created_by_id", STAYS_AND_KEEPS_THE_ACCOUNT),
            entry("organization_admin.invited_by_id", STAYS_AND_KEEPS_THE_ACCOUNT),
            entry("organization_admin.user_id", STAYS_AND_KEEPS_THE_ACCOUNT),
            entry("pickleball_stats.user_id", GOES_WITH_THE_ACCOUNT),
            entry("resource_metadata.user_id", STAYS_AND_KEEPS_THE_ACCOUNT),
            entry("soccer_stats.user_id", GOES_WITH_THE_ACCOUNT),
            entry("standing_rsvp.user_id", STAYS_AND_KEEPS_THE_ACCOUNT),
            entry("stats_save_request.saver_id", GOES_WITH_THE_ACCOUNT),
            entry("team_instance_members.user_id", GOES_WITH_THE_ACCOUNT),
            entry("tennis_stats.user_id", GOES_WITH_THE_ACCOUNT),
            entry("user_block.blocked_id", GOES_WITH_THE_ACCOUNT),
            entry("user_block.blocker_id", GOES_WITH_THE_ACCOUNT),
            entry("user_ical_token.user_id", GOES_WITH_THE_ACCOUNT),
            entry("user_preferences.user_id", GOES_WITH_THE_ACCOUNT),
            entry("volleyball_stats.user_id", GOES_WITH_THE_ACCOUNT));

    @Autowired
    private JdbcTemplate jdbc;

    private Map<String, WhenTheAccountIsDeleted> rulesInTheDatabase;

    @BeforeEach
    void readTheRulesInTheDatabase() {
        rulesInTheDatabase = jdbc.queryForList("""
                        select c.conrelid::regclass || '.' || a.attname as reference, c.confdeltype::text as on_delete
                        from pg_constraint c
                        join pg_attribute a on a.attrelid = c.conrelid and a.attnum = any (c.conkey)
                        where c.contype = 'f' and c.confrelid = 'playground_user'::regclass
                        """).stream()
                .collect(Collectors.toMap(
                        row -> (String) row.get("reference"),
                        row -> WhenTheAccountIsDeleted.of((String) row.get("on_delete"))));
    }

    @Test
    void everyReferenceToAnAccount_statesWhatHappensWhenTheAccountIsDeleted() {
        assertThat(rulesInTheDatabase.entrySet())
                .filteredOn(reference -> reference.getValue() != STATED_RULES.get(reference.getKey()))
                .as(
                        "These columns point at an account, and STATED_RULES in %s does not say so, or says another rule."
                                + " Decide what happens to the row when its account is deleted: ON DELETE CASCADE if it means"
                                + " nothing without the person (%s); ON DELETE SET NULL if it stays and need not say who (%s);"
                                + " no ON DELETE if other people still need the row and whose it was, so the account's row"
                                + " cannot be removed (%s). Write that in the migration file, then the entry here",
                        AccountReferencesConventionsTest.class.getSimpleName(),
                        GOES_WITH_THE_ACCOUNT,
                        STAYS_WITHOUT_THE_ACCOUNT,
                        STAYS_AND_KEEPS_THE_ACCOUNT)
                .isEmpty();
    }

    @Test
    void everyStatedRule_isAboutAReferenceThatExists() {
        assertThat(STATED_RULES.keySet())
                .filteredOn(reference -> !rulesInTheDatabase.containsKey(reference))
                .as("These columns are gone, or no longer point at an account: delete their entries")
                .isEmpty();
    }

    @Test
    void everyColumnNamedForAnAccount_isAForeignKey() {
        assertThat(jdbc.queryForList("""
                        select table_name || '.' || column_name
                        from information_schema.columns
                        where table_schema = 'public' and column_name ~ '(^|_)(user|by)_id$'
                        """, String.class))
                .filteredOn(column -> !rulesInTheDatabase.containsKey(column))
                .as("These columns are named for an account, but the database does not know that they point at one:"
                        + " add REFERENCES playground_user (id) in the migration file")
                .isEmpty();
    }

    enum WhenTheAccountIsDeleted {
        GOES_WITH_THE_ACCOUNT,
        STAYS_WITHOUT_THE_ACCOUNT,
        STAYS_AND_KEEPS_THE_ACCOUNT;

        private static WhenTheAccountIsDeleted of(String confdeltype) {
            return switch (confdeltype) {
                case "c" -> GOES_WITH_THE_ACCOUNT;
                case "n" -> STAYS_WITHOUT_THE_ACCOUNT;
                case "a", "r" -> STAYS_AND_KEEPS_THE_ACCOUNT;
                default -> throw new IllegalArgumentException("No rule for confdeltype " + confdeltype);
            };
        }
    }
}
