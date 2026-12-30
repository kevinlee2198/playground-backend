package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.integration.StatementCounter.Statements;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.graphql.test.tester.GraphQlTester;

class InvitationsIntegrationTest extends AbstractFollowIntegrationTest {

    private static final String INVITED = "members { person { user { id } } } invitations { id } notInvited";
    private static final String WHO =
            "id community { id kind name } invitee { name user { id } } invitedBy { name user { id } }";

    private Account founder;
    private Account invitee;
    private Account member;
    private Account stranger;
    private LeagueTestFixtures leagues;
    private GroupTestFixtures groups;

    enum Kind {
        LEAGUE("leagueId", MemberTestFixtures.LEAGUE, "archiveLeague(leagueId: %s)"),
        GROUP("groupId", MemberTestFixtures.GROUP, "archiveGroup(groupId: %s)"),
        ORGANIZATION("organizationId", MemberTestFixtures.ORGANIZATION, "archiveOrganization(organizationId: %s)");

        private final String ref;
        private final String query;
        private final String archive;

        Kind(String ref, String query, String archive) {
            this.ref = ref;
            this.query = query;
            this.archive = archive;
        }
    }

    @BeforeEach
    void people() {
        founder = account("inv-founder");
        invitee = account("inv-invitee");
        member = account("inv-member");
        stranger = account("inv-stranger");
        leagues = new LeagueTestFixtures(founder.tester());
        groups = new GroupTestFixtures(founder.tester());
    }

    @ParameterizedTest
    @EnumSource
    void whoAccepts_isIn_asAMember_andInAnOrganizationAsAnAdministrator(Kind kind) {
        String id = created(kind);

        Map<String, Object> accepted = mutation(
                invitee,
                MemberTestFixtures.accept(invited(kind, id, invitee)),
                "... on AcceptInvitationResponse { community { id viewerMember { role } } }");

        String role = kind == Kind.ORGANIZATION ? "ADMIN" : "MEMBER";
        assertThat(accepted.get("community")).isEqualTo(Map.of("id", id, "viewerMember", Map.of("role", role)));
        assertThat(membershipRows.active(Long.valueOf(id), invitee.id())).isOne();
    }

    @ParameterizedTest
    @EnumSource
    void onlyTheInvitee_answersAnInvitation_andOthersGetTheAnswerOfAMissingOne(Kind kind) {
        String id = created(kind);
        joinedMember(kind, id);
        String invitation = invited(kind, id, invitee);

        for (Account other : List.of(founder, member, stranger)) {
            assertThat(answer(other, MemberTestFixtures.accept(invitation)))
                    .isEqualTo(answer(other, MemberTestFixtures.accept("999999999")))
                    .containsEntry("__typename", REFUSED);
            assertThat(answer(other, declining(invitation)))
                    .isEqualTo(answer(other, declining("999999999")))
                    .containsEntry("__typename", REFUSED);
        }

        assertThat(statusOf(invitation)).isEqualTo("SENT");
        assertThat(typename(invitee, declining(invitation))).isEqualTo("DeclineInvitationResponse");
        assertThat(statusOf(invitation)).isEqualTo("DECLINED");
    }

    @ParameterizedTest
    @EnumSource
    void onlyAdministrators_takeAnInvitationBack(Kind kind) {
        String id = created(kind);
        joinedMember(kind, id);
        String invitation = invited(kind, id, invitee);
        List<Account> others =
                kind == Kind.ORGANIZATION ? List.of(invitee, stranger) : List.of(invitee, stranger, member);

        for (Account other : others) {
            assertThat(answer(other, revoking(invitation)))
                    .isEqualTo(answer(other, revoking("999999999")))
                    .containsEntry("__typename", REFUSED);
        }
        assertThat(statusOf(invitation)).isEqualTo("SENT");

        assertThat(typename(founder, revoking(invitation))).isEqualTo("RevokeInvitationResponse");
        assertThat(typename(founder, revoking(invitation))).isEqualTo("RevokeInvitationResponse");
        assertThat(typename(invitee, MemberTestFixtures.accept(invitation))).isEqualTo(REFUSED);
        assertThat(typename(invitee, declining(invitation))).isEqualTo(REFUSED);
        assertThat(membershipRows.all(Long.valueOf(id), invitee.id())).isZero();
    }

    @ParameterizedTest
    @EnumSource
    void theOpenInvitations_areForAdministratorsOnly_andEverybodyReadsTheirOwn(Kind kind) {
        String id = created(kind);
        joinedMember(kind, id);
        String invitation = invited(kind, id, invitee);

        assertThat(openInvitations(founder.tester(), kind, id)).containsExactly(invitation);
        if (kind != Kind.ORGANIZATION) {
            assertThat(openInvitations(member.tester(), kind, id)).isEmpty();
        }
        if (kind != Kind.GROUP) {
            assertThat(openInvitations(stranger.tester(), kind, id)).isEmpty();
            assertThat(openInvitations(graphQlTester, kind, id)).isEmpty();
        }
        assertThat(myInvitations(invitee, "id")).extracting("id").containsExactly(invitation);
        for (Account other : List.of(founder, member, stranger)) {
            assertThat(myInvitations(other, "id")).isEmpty();
        }
    }

    @Test
    void anAnsweredOrRevokedInvitation_isInNeitherList() {
        String league = created(Kind.LEAGUE);
        String group = created(Kind.GROUP);
        String organization = created(Kind.ORGANIZATION);
        does(invitee, MemberTestFixtures.accept(invited(Kind.LEAGUE, league, invitee)));
        does(invitee, declining(invited(Kind.GROUP, group, invitee)));
        does(founder, revoking(invited(Kind.ORGANIZATION, organization, invitee)));

        assertThat(myInvitations(invitee, "id")).isEmpty();
        assertThat(openInvitations(founder.tester(), Kind.LEAGUE, league)).isEmpty();
        assertThat(openInvitations(founder.tester(), Kind.GROUP, group)).isEmpty();
        assertThat(openInvitations(founder.tester(), Kind.ORGANIZATION, organization))
                .isEmpty();
    }

    @Test
    void bothLists_startWithTheNewest_andLoadPageAfterPage() {
        String league = created(Kind.LEAGUE);
        List<String> sent = Stream.of(invitee, member, stranger)
                .map(person -> invited(Kind.LEAGUE, league, person))
                .toList();
        List<String> own = IntStream.range(0, 3)
                .mapToObj(_ -> invited(Kind.GROUP, created(Kind.GROUP), invitee))
                .toList();

        assertThat(pageByPage(founder, "league(idOrSlug: \"%s\")".formatted(league), "openInvitations"))
                .isEqualTo(sent.reversed());
        assertThat(pageByPage(invitee, null, "myInvitations"))
                .isEqualTo(Stream.concat(Stream.of(sent.getFirst()), own.stream())
                        .toList()
                        .reversed());
    }

    @Test
    void whereTheyAreInvited_isShownToThem_alsoWhenTheyMayNotReadIt() {
        String group = created(Kind.GROUP);
        invited(Kind.GROUP, group, invitee);

        assertThat(myInvitations(invitee, WHO)).singleElement().satisfies(invitation -> {
            assertThat(invitation.get("community")).isEqualTo(Map.of("id", group, "kind", "GROUP", "name", "Hoops"));
            assertThat(invitation.get("invitedBy"))
                    .extracting("user")
                    .isEqualTo(Map.of("id", founder.id().toString()));
        });
        invitee.tester()
                .document("{ group(id: \"%s\") { id } }".formatted(group))
                .execute()
                .path("group")
                .valueIsNull();
    }

    @Test
    void somebodyInABlock_isListedWithoutNameAndAccount_onBothSides() {
        String league = created(Kind.LEAGUE);
        invited(Kind.LEAGUE, league, invitee);
        block(invitee, founder);

        assertThat(myInvitations(invitee, WHO))
                .singleElement()
                .extracting("invitedBy")
                .hasToString("{name=null, user=null}");
        founder.tester()
                .document("{ league(idOrSlug: \"%s\") { openInvitations { edges { node { %s } } } } }"
                        .formatted(league, WHO))
                .execute()
                .path("league.openInvitations.edges[*].node.invitee")
                .entityList(MAP)
                .satisfies(invitees -> assertThat(invitees).singleElement().hasToString("{name=null, user=null}"));
    }

    @Test
    void theAnswer_saysWhoIsIn_whoHasAnInvitation_andWhoWasNotInvited_withoutAReason() {
        String league = created(Kind.LEAGUE);
        joinedMember(Kind.LEAGUE, league);
        String before = invited(Kind.LEAGUE, league, invitee);
        Account blocking = account("inv-blocking");
        Account blocked = account("inv-blocked");
        Account declined = account("inv-declined");
        block(blocking, founder);
        block(founder, blocked);
        does(declined, declining(invited(Kind.LEAGUE, league, declined)));

        Map<String, Object> answer = invite(
                founder,
                Kind.LEAGUE,
                league,
                Stream.of(member, invitee, stranger, blocking, blocked, declined, stranger)
                        .map(Account::id)
                        .toList(),
                999999999L);

        assertThat(answer.get("members")).hasToString("[{person={user={id=%d}}}]".formatted(member.id()));
        assertThat(answer.get("invitations")).asList().hasSize(2).contains(Map.of("id", before));
        assertThat(answer.get("notInvited"))
                .asList()
                .containsExactlyInAnyOrder(
                        blocking.id().toString(),
                        blocked.id().toString(),
                        declined.id().toString(),
                        "999999999");
        assertThat(sentTo(league, stranger)).isOne();
        assertThat(sentTo(league, invitee)).isOne();
        assertThat(sentTo(league, declined)).isOne();
        assertThat(sentTo(league, blocking) + sentTo(league, blocked)).isZero();
    }

    @Test
    void whoDeclined_isNotInvitedAgain_untilTheyWereInAfterIt() {
        String league = created(Kind.LEAGUE);
        String token = leagues.shareInviteLink("leagueId", league);
        String declined = invited(Kind.LEAGUE, league, invitee);
        does(invitee, declining(declined));
        assertThat(typename(invitee, declining(declined))).isEqualTo("DeclineInvitationResponse");
        assertThat(typename(invitee, MemberTestFixtures.accept(declined))).isEqualTo(REFUSED);

        assertThat(invite(founder, Kind.LEAGUE, league, List.of(invitee.id())).get("notInvited"))
                .isEqualTo(List.of(invitee.id().toString()));

        does(invitee, MemberTestFixtures.joinByLink(token));
        leagues.removeMember(league, invitee.id());

        does(invitee, MemberTestFixtures.accept(invited(Kind.LEAGUE, league, invitee)));
        assertThat(membershipRows.active(Long.valueOf(league), invitee.id())).isOne();
    }

    @Test
    void joiningByTheLink_closesTheInvitation_soThatItDoesNotUndoARemoval() {
        String league = created(Kind.LEAGUE);
        String invitation = invited(Kind.LEAGUE, league, invitee);
        does(invitee, MemberTestFixtures.joinByLink(leagues.shareInviteLink("leagueId", league)));
        assertThat(statusOf(invitation)).isEqualTo("ACCEPTED");
        leagues.removeMember(league, invitee.id());

        assertThat(typename(invitee, MemberTestFixtures.accept(invitation))).isEqualTo(REFUSED);
        assertThat(membershipRows.active(Long.valueOf(league), invitee.id())).isZero();
    }

    @Test
    void acceptingAgain_isASuccess_whileTheyAreIn() {
        String league = created(Kind.LEAGUE);
        String invitation = invited(Kind.LEAGUE, league, invitee);
        does(invitee, MemberTestFixtures.accept(invitation));

        does(invitee, MemberTestFixtures.accept(invitation));

        assertThat(membershipRows.all(Long.valueOf(league), invitee.id())).isOne();
    }

    @ParameterizedTest
    @EnumSource
    void closingIt_takesTheOpenInvitationsBack_andNobodyIsInvitedAfterThat(Kind kind) {
        String id = created(kind);
        String invitation = invited(kind, id, invitee);
        does(founder, kind.archive.formatted(id));

        assertThat(statusOf(invitation)).isEqualTo("REVOKED");
        assertThat(typename(invitee, MemberTestFixtures.accept(invitation))).isEqualTo(REFUSED);
        assertThat(myInvitations(invitee, "id")).isEmpty();
        assertThat(invite(founder, kind, id, List.of(stranger.id()))).containsEntry("__typename", REFUSED);
        assertThat(membershipRows.all(Long.valueOf(id), invitee.id())).isZero();
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 61})
    void nobody_orMoreThanSixtyAtOnce_mustBeFixed(int size) {
        String league = created(Kind.LEAGUE);
        List<Long> people =
                IntStream.range(0, size).mapToObj(index -> 999_000_000L + index).toList();

        assertThat(invite(founder, Kind.LEAGUE, league, people)).containsEntry("__typename", "InputError");
    }

    @Test
    void sixtyNewInvitationsInAnHour_overAllOnesCommunities_andWhoHasOneAlreadyCostsNothing() {
        String league = created(Kind.LEAGUE);
        List<Long> sixty = IntStream.range(0, 60).mapToObj(_ -> savedAccount()).toList();

        assertThat(invite(founder, Kind.LEAGUE, league, sixty).get("invitations"))
                .asList()
                .hasSize(60);
        assertThat(invite(founder, Kind.LEAGUE, league, sixty).get("invitations"))
                .asList()
                .hasSize(60);
        String group = created(Kind.GROUP);
        assertThat(invite(founder, Kind.GROUP, group, List.of(invitee.id())))
                .containsEntry("__typename", "RateLimitedError");
        assertThat(sentTo(group, invitee)).isZero();
    }

    @Test
    void ownInvitations_costTheSame_howeverManyThereAre() {
        List<Statements> statements = new ArrayList<>();
        for (int size : List.of(1, 3)) {
            Account person = account("inv-with-" + size);
            for (int number = 0; number < size; number++) {
                invited(Kind.LEAGUE, created(Kind.LEAGUE), person);
            }
            awaitEventPublicationsDrained();
            statements.add(StatementCounter.preparedStatements(
                    () -> assertThat(myInvitations(person, WHO)).hasSize(size)));
        }

        assertCostTheSame(statements);
    }

    @Test
    void openInvitations_costTheSame_howeverManyThereAre() {
        String league = created(Kind.LEAGUE);
        List<Statements> statements = new ArrayList<>();
        for (List<Account> invitees : List.of(List.of(invitee), List.of(member, stranger))) {
            invitees.forEach(person -> invited(Kind.LEAGUE, league, person));
            awaitEventPublicationsDrained();
            statements.add(StatementCounter.preparedStatements(() -> founder.tester()
                    .document("{ league(idOrSlug: \"%s\") { openInvitations { edges { node { %s } } } } }"
                            .formatted(league, WHO))
                    .executeAndVerify()));
        }

        assertThat(openInvitations(founder.tester(), Kind.LEAGUE, league)).hasSize(3);
        assertCostTheSame(statements);
    }

    @Test
    void whoIsInvited_andWhoSentIt_areReadTogether() {
        invited(Kind.LEAGUE, created(Kind.LEAGUE), invitee);
        awaitEventPublicationsDrained();

        Statements oneOfThem =
                StatementCounter.preparedStatements(() -> myInvitations(invitee, "invitee { name user { id } }"));
        Statements both = StatementCounter.preparedStatements(
                () -> myInvitations(invitee, "invitee { name user { id } } invitedBy { name user { id } }"));

        assertThat(both.count())
                .as("both, %s%none of them, %s", both, oneOfThem)
                .isEqualTo(oneOfThem.count());
    }

    private static void assertCostTheSame(List<Statements> ofOneAndOfThree) {
        assertThat(ofOneAndOfThree.getLast().count())
                .as("for three, %s%nfor one, %s", ofOneAndOfThree.getLast(), ofOneAndOfThree.getFirst())
                .isEqualTo(ofOneAndOfThree.getFirst().count());
    }

    private String created(Kind kind) {
        return switch (kind) {
            case LEAGUE -> leagues.createLeague(null, "Hoops", "PUBLIC");
            case GROUP -> groups.createGroup("Hoops");
            case ORGANIZATION -> leagues.createOrganization("Hoops");
        };
    }

    private void joinedMember(Kind kind, String id) {
        if (kind != Kind.ORGANIZATION) {
            MemberTestFixtures.join(founder.tester(), kind.ref, id, member.tester(), member.id());
        }
    }

    private String invited(Kind kind, String id, Account person) {
        return MemberTestFixtures.invite(founder.tester(), kind.ref, id, person.id());
    }

    private static Map<String, Object> invite(Account caller, Kind kind, String id, List<Long> people, Long... others) {
        String userIds = Stream.concat(people.stream(), Stream.of(others))
                .map(userId -> "\"" + userId + "\"")
                .collect(Collectors.joining(", "));
        return mutation(
                caller,
                "inviteMembers(in: { %s: \"%s\" }, userIds: [%s])".formatted(kind.ref, id, userIds),
                "... on InviteMembersResponse { " + INVITED + " }");
    }

    private Long savedAccount() {
        Long id = nativeId();
        rosters.saveAccount(id, "inv-sub-" + id, "inv" + id, "Saved", "Account");
        return id;
    }

    private static String declining(String invitation) {
        return "declineInvitation(invitationId: \"%s\")".formatted(invitation);
    }

    private static String revoking(String invitation) {
        return "revokeInvitation(invitationId: \"%s\")".formatted(invitation);
    }

    private static Map<String, Object> answer(Account caller, String call) {
        return mutation(caller, call, "... on Error { message }");
    }

    private static String typename(Account caller, String call) {
        return MemberTestFixtures.answer(caller.tester(), call);
    }

    private static void does(Account caller, String call) {
        MemberTestFixtures.does(caller.tester(), call);
    }

    private static List<String> openInvitations(GraphQlTester viewer, Kind kind, String id) {
        return viewer.document("{ community: %s { openInvitations { edges { node { id } } } } }"
                        .formatted(kind.query.formatted(id)))
                .execute()
                .path("community.openInvitations.edges[*].node.id")
                .entityList(String.class)
                .get();
    }

    private static List<Map<String, Object>> myInvitations(Account viewer, String selection) {
        return viewer.tester()
                .document("{ myInvitations { edges { node { " + selection + " } } } }")
                .execute()
                .path("myInvitations.edges[*].node")
                .entityList(MAP)
                .get();
    }

    private static List<String> pageByPage(Account viewer, String parent, String list) {
        List<String> all = new ArrayList<>();
        String after = null;
        do {
            String field = "%s(first: 2%s) { edges { node { id } } pageInfo { hasNextPage endCursor } }"
                    .formatted(list, after == null ? "" : ", after: \"" + after + "\"");
            GraphQlTester.Response page = viewer.tester()
                    .document(parent == null ? "{ " + field + " }" : "{ parent: " + parent + " { " + field + " } }")
                    .execute();
            String path = parent == null ? list : "parent." + list;
            all.addAll(page.path(path + ".edges[*].node.id")
                    .entityList(String.class)
                    .hasSizeLessThan(3)
                    .get());
            after = page.path(path + ".pageInfo.hasNextPage")
                            .entity(Boolean.class)
                            .get()
                    ? page.path(path + ".pageInfo.endCursor")
                            .entity(String.class)
                            .get()
                    : null;
        } while (after != null);
        return all;
    }

    private String statusOf(String invitation) {
        return jdbcTemplate.queryForObject(
                "select status from invitation where id = ?", String.class, Long.valueOf(invitation));
    }

    private int sentTo(String community, Account person) {
        return jdbcTemplate.queryForObject(
                "select count(*) from invitation where community_id = ? and invitee_user_id = ?",
                Integer.class,
                Long.valueOf(community),
                person.id());
    }
}
