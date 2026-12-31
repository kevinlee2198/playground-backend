package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mockingDetails;

import com.wilton.playground.common.security.service.PermissionService;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

class CommunityActionsMatchTheChecksIntegrationTest extends AbstractFollowIntegrationTest {

    private static final String CAN_UPDATE = "can(action: UPDATE)";

    @MockitoSpyBean
    private PermissionService permissionService;

    private Account founder;
    private Account member;
    private Account stranger;
    private LeagueTestFixtures leagues;
    private GroupTestFixtures groups;

    enum Kind {
        LEAGUE(
                "league",
                "updateLeague(input: { leagueId: %s, name: \"Renamed\" })",
                "archiveLeague(leagueId: %s)",
                "myLeagues"),
        GROUP(
                "group",
                "updateGroup(input: { groupId: %s, name: \"Renamed\" })",
                "archiveGroup(groupId: %s)",
                "myGroups"),
        ORGANIZATION(
                "organization",
                "updateOrganization(input: { organizationId: %s, name: \"Renamed\" })",
                "archiveOrganization(organizationId: %s)",
                "myOrganizations");

        private final String query;
        private final String edit;
        private final String close;
        private final String list;

        Kind(String query, String edit, String close, String list) {
            this.query = query;
            this.edit = edit;
            this.close = close;
            this.list = list;
        }

        String byId(String id) {
            return "%s(%s: \"%s\")".formatted(query, this == LEAGUE ? "idOrSlug" : "id", id);
        }
    }

    enum Person {
        FOUNDER,
        ADMIN_OF_THE_ORGANIZATION,
        MEMBER,
        STRANGER
    }

    private record Cost(long statements, long policyRequests) {

        Cost plus(long moreStatements, long morePolicyRequests) {
            return new Cost(statements + moreStatements, policyRequests + morePolicyRequests);
        }
    }

    @BeforeEach
    void people() {
        founder = account("com-founder");
        member = account("com-member");
        stranger = account("com-stranger");
        leagues = new LeagueTestFixtures(founder.tester());
        groups = new GroupTestFixtures(founder.tester());
    }

    @ParameterizedTest(name = "{1}, {0}: {2}")
    @CsvSource({
        "LEAGUE,       FOUNDER,                   true",
        "LEAGUE,       ADMIN_OF_THE_ORGANIZATION, true",
        "LEAGUE,       MEMBER,                    false",
        "LEAGUE,       STRANGER,                  false",
        "GROUP,        FOUNDER,                   true",
        "GROUP,        MEMBER,                    false",
        "ORGANIZATION, FOUNDER,                   true",
        "ORGANIZATION, ADMIN_OF_THE_ORGANIZATION, true",
        "ORGANIZATION, STRANGER,                  false"
    })
    void thePageIsTold_whatEditingAndClosingThenDo(Kind kind, Person person, boolean expected) {
        String organization = leagues.createOrganization("Metro");
        String id = created(kind, organization);
        Account viewer = joined(person, kind, organization, id);

        assertThat(told(viewer.tester(), kind, id)).isEqualTo(expected);
        assertThat(succeeds(viewer, kind.edit.formatted(id))).as("editing").isEqualTo(expected);
        assertThat(succeeds(viewer, kind.close.formatted(id))).as("closing").isEqualTo(expected);
    }

    @ParameterizedTest
    @EnumSource
    void anArchivedOne_offersNothing_andItsAdminCannotEditIt(Kind kind) {
        String id = created(kind, leagues.createOrganization("Metro"));
        assertThat(succeeds(founder, kind.close.formatted(id))).isTrue();

        assertThat(told(founder.tester(), kind, id)).isFalse();
        assertThat(succeeds(founder, kind.edit.formatted(id))).isFalse();
    }

    @ParameterizedTest
    @EnumSource(names = "GROUP", mode = EnumSource.Mode.EXCLUDE)
    void aVisitor_mayChangeNothing(Kind kind) {
        String id = created(kind, leagues.createOrganization("Metro"));

        assertThat(told(graphQlTester, kind, id)).isFalse();
    }

    @ParameterizedTest
    @EnumSource
    void aList_costsOneReadAndOnePolicyRequestMore_howeverManyItHas(Kind kind) {
        List<Long> extraStatements = List.of(1L, 3L).stream()
                .map(size -> {
                    Account owner = account("com-owner-of-" + size);
                    LeagueTestFixtures own = new LeagueTestFixtures(owner.tester());
                    for (int number = 0; number < size; number++) {
                        String organization = own.createOrganization("Org " + size + number);
                        switch (kind) {
                            case LEAGUE -> own.createLeague(organization, "League " + number, "UNLISTED");
                            case GROUP -> new GroupTestFixtures(owner.tester()).createGroup("Group " + size + number);
                            case ORGANIZATION -> {}
                        }
                    }
                    Cost plain = costOf(() -> listed(owner, kind, "id"));
                    Cost withTheAction = costOf(() ->
                            assertThat(listed(owner, kind, "id " + CAN_UPDATE)).hasSize(size.intValue()));
                    assertThat(withTheAction.policyRequests() - plain.policyRequests())
                            .as("policy requests for %d", size)
                            .isOne();
                    return withTheAction.statements() - plain.statements();
                })
                .toList();

        assertThat(Collections.max(extraStatements))
                .as("statements more for one and for three: %s", extraStatements)
                .isEqualTo(Collections.min(extraStatements));
    }

    @Test
    void aLeagueItsOrganizationAndAGroup_inOneQuery_areEachAnswered() {
        String organization = leagues.createOrganization("Metro");
        String league = leagues.createLeague(organization, "Hoops", "PUBLIC");
        leagues.addOrgAdmin(organization, stranger.tester(), stranger.id());
        String group = groups.createGroup("Pickup");
        groups.addMember(group, stranger.tester(), stranger.id());

        GraphQlTester.Response response = stranger.tester()
                .document("query { league(idOrSlug: \"%s\") { %s organization { %s } } group(id: \"%s\") { %s } }"
                        .formatted(league, CAN_UPDATE, CAN_UPDATE, group, CAN_UPDATE))
                .execute();

        assertSoftly(softly -> {
            softly.assertThat(yes(response, "league.can")).isTrue();
            softly.assertThat(yes(response, "league.organization.can")).isTrue();
            softly.assertThat(yes(response, "group.can")).isFalse();
        });
    }

    @ParameterizedTest(name = "{1}, {0}: {2}")
    @CsvSource({
        "LEAGUE,       FOUNDER,                   false",
        "LEAGUE,       ADMIN_OF_THE_ORGANIZATION, false",
        "LEAGUE,       MEMBER,                    true",
        "LEAGUE,       STRANGER,                  false",
        "GROUP,        FOUNDER,                   false",
        "GROUP,        MEMBER,                    true",
        "ORGANIZATION, FOUNDER,                   false",
        "ORGANIZATION, STRANGER,                  false"
    })
    void thePageIsTold_whetherLeavingWorks_andTheOnlyAdminCannot(Kind kind, Person person, boolean expected) {
        String organization = leagues.createOrganization("Metro");
        String id = kind == Kind.LEAGUE && person == Person.FOUNDER
                ? leagues.createLeague(null, "Alone", "PUBLIC")
                : created(kind, organization);
        Account viewer = joined(person, kind, organization, id);

        assertThat(toldAboutLeaving(viewer.tester(), kind, id)).isEqualTo(expected);
        assertThat(succeeds(viewer, leaving(kind, id))).isEqualTo(expected);
    }

    @ParameterizedTest
    @EnumSource(names = "ORGANIZATION", mode = EnumSource.Mode.EXCLUDE)
    void anArchivedOne_canStillBeLeft(Kind kind) {
        String id = created(kind, leagues.createOrganization("Metro"));
        joined(Person.MEMBER, kind, null, id);
        assertThat(succeeds(founder, kind.close.formatted(id))).isTrue();

        assertThat(toldAboutLeaving(member.tester(), kind, id)).isTrue();
        assertThat(succeeds(member, leaving(kind, id))).isTrue();
    }

    @Test
    void aGroupsPageIsTold_whetherAGameCanBeAdded_forEveryMember_untilItIsArchived() {
        String id = groups.createGroup("Pickup");
        joined(Person.MEMBER, Kind.GROUP, null, id);
        for (Account each : List.of(founder, member)) {
            assertThat(toldAboutAddingAGame(each, id)).isTrue();
            assertThat(succeeds(each, planningAGameIn(id))).isTrue();
        }

        assertThat(succeeds(founder, Kind.GROUP.close.formatted(id))).isTrue();

        for (Account each : List.of(founder, member)) {
            assertThat(toldAboutAddingAGame(each, id)).isFalse();
            assertThat(succeeds(each, planningAGameIn(id))).isFalse();
        }
    }

    private static boolean toldAboutAddingAGame(Account viewer, String groupId) {
        return yes(
                viewer.tester()
                        .document("query { group(id: %s) { can(action: ADD_GAME) } }".formatted(groupId))
                        .execute(),
                "group.can");
    }

    private static String planningAGameIn(String groupId) {
        return "createGame(input: { sport: { basketball: { format: FIVE_ON_FIVE } }, requestId: \"%s\", localStart: \"2030-01-08T19:00\", timeZone: \"UTC\", groupId: %s })"
                .formatted(UUID.randomUUID(), groupId);
    }

    @ParameterizedTest(name = "{0}, of {2}, by {1}: {3}")
    @CsvSource({
        "LEAGUE,       FOUNDER, member,  true,  true",
        "LEAGUE,       FOUNDER, founder, false, false",
        "LEAGUE,       MEMBER,  member,  false, false",
        "GROUP,        FOUNDER, member,  true,  true",
        "GROUP,        FOUNDER, founder, false, false",
        "GROUP,        MEMBER,  founder, false, false",
        "ORGANIZATION, FOUNDER, founder, false, false",
        "ORGANIZATION, FOUNDER, member,  true,  false"
    })
    void aMembersPage_isTold_whatTakingThemOutAndAnotherRoleThenDo(
            Kind kind, Person person, String target, boolean remove, boolean changeRole) {
        String id = kind == Kind.LEAGUE
                ? leagues.createLeague(null, "Alone", "PUBLIC")
                : created(kind, leagues.createOrganization("Metro"));
        if (kind == Kind.ORGANIZATION) {
            leagues.addOrgAdmin(id, member.tester(), member.id());
            if (target.equals("founder")) {
                MemberTestFixtures.does(member.tester(), leaving(kind, id));
            }
        } else {
            joined(Person.MEMBER, kind, null, id);
        }
        Account viewer = person == Person.MEMBER ? member : founder;
        Long targetId = target.equals("founder") ? founder.id() : member.id();

        GraphQlTester.Response page =
                viewer.tester().document("""
                        { community: %s { members { edges { node {
                          id person { user { id } }
                          remove: can(action: REMOVE) changeRole: can(action: CHANGE_ROLE)
                        } } } } }
                        """.formatted(kind.byId(id))).execute();
        String node = "community.members.edges[?(@.node.person.user.id == '%d')].node.".formatted(targetId);
        String memberId = page.path(node + "id").entityList(String.class).get().getFirst();

        page.path(node + "remove").entityList(Boolean.class).containsExactly(remove);
        page.path(node + "changeRole").entityList(Boolean.class).containsExactly(changeRole);
        assertThat(succeeds(viewer, MemberTestFixtures.changeRole(memberId, "SCOREKEEPER")))
                .isEqualTo(changeRole && kind == Kind.LEAGUE);
        assertThat(succeeds(viewer, MemberTestFixtures.remove(memberId))).isEqualTo(remove);
    }

    @ParameterizedTest(name = "{1}, {0}: {2}")
    @CsvSource({
        "LEAGUE,       FOUNDER,                   true",
        "LEAGUE,       ADMIN_OF_THE_ORGANIZATION, true",
        "LEAGUE,       MEMBER,                    false",
        "LEAGUE,       STRANGER,                  false",
        "GROUP,        FOUNDER,                   true",
        "GROUP,        MEMBER,                    false"
    })
    void thePageIsTold_whetherSomebodyCanBeAddedByName(Kind kind, Person person, boolean expected) {
        String organization = leagues.createOrganization("Metro");
        String id = created(kind, organization);
        Account viewer = joined(person, kind, organization, id);

        assertThat(toldAboutAdding(viewer, kind, id)).isEqualTo(expected);
        assertThat(succeeds(viewer, adding(kind, id))).isEqualTo(expected);
    }

    @ParameterizedTest
    @EnumSource(names = "ORGANIZATION", mode = EnumSource.Mode.EXCLUDE)
    void inAnArchivedOne_nobodyIsAddedOrRenamed_butCanStillBeTakenOut(Kind kind) {
        String id = created(kind, leagues.createOrganization("Metro"));
        String typed = MemberTestFixtures.addTypedName(founder.tester(), kind.query + "Id", id, "Sam");
        assertThat(succeeds(founder, kind.close.formatted(id))).isTrue();

        assertThat(toldAboutAdding(founder, kind, id)).isFalse();
        assertThat(succeeds(founder, adding(kind, id))).isFalse();
        assertThat(toldAboutTheTypedName(founder, kind, id, "UPDATE")).containsExactly(false);
        assertThat(succeeds(founder, MemberTestFixtures.rename(typed, "Samuel")))
                .isFalse();
        assertThat(toldAboutTheTypedName(founder, kind, id, "REMOVE")).containsExactly(true);
        assertThat(succeeds(founder, MemberTestFixtures.remove(typed))).isTrue();
    }

    @ParameterizedTest(name = "{1}, {0}: {2}")
    @CsvSource({"LEAGUE, FOUNDER, true", "LEAGUE, MEMBER, false", "GROUP, FOUNDER, true", "GROUP, MEMBER, false"})
    void aTypedNamesPage_isTold_whetherItCanBeRenamed_andNobodyElseCan(Kind kind, Person person, boolean expected) {
        String id = created(kind, leagues.createOrganization("Metro"));
        String typed = MemberTestFixtures.addTypedName(founder.tester(), kind.query + "Id", id, "Sam");
        Account viewer = joined(person, kind, null, id);

        assertThat(toldAboutTheTypedName(viewer, kind, id, "UPDATE")).containsExactly(expected);
        assertThat(succeeds(viewer, MemberTestFixtures.rename(typed, "Samuel"))).isEqualTo(expected);
        assertThat(membersPage(founder, kind, id, "UPDATE")
                        .path("community.members.edges[?(@.node.person.user != null)].node.can")
                        .entityList(Boolean.class)
                        .get())
                .isNotEmpty()
                .containsOnly(false);
    }

    @ParameterizedTest
    @EnumSource(names = "ORGANIZATION", mode = EnumSource.Mode.EXCLUDE)
    void aStranger_changesNobody(Kind kind) {
        String id = created(kind, leagues.createOrganization("Metro"));
        String typed = MemberTestFixtures.addTypedName(founder.tester(), kind.query + "Id", id, "Sam");

        assertThat(succeeds(stranger, adding(kind, id))).isFalse();
        assertThat(succeeds(stranger, MemberTestFixtures.rename(typed, "Samuel")))
                .isFalse();
        assertThat(succeeds(stranger, MemberTestFixtures.remove(typed))).isFalse();

        founder.tester()
                .document("{ community: %s { members { edges { node { person { name user { id } } } } } } }"
                        .formatted(kind.byId(id)))
                .execute()
                .path("community.members.edges[?(@.node.person.user == null)].node.person.name")
                .entityList(String.class)
                .containsExactly("Sam");
    }

    @ParameterizedTest(name = "{1}, {0}: {2}")
    @CsvSource({
        "LEAGUE,       FOUNDER,                   true",
        "LEAGUE,       ADMIN_OF_THE_ORGANIZATION, true",
        "LEAGUE,       MEMBER,                    false",
        "LEAGUE,       STRANGER,                  false",
        "GROUP,        FOUNDER,                   true",
        "GROUP,        MEMBER,                    false",
        "GROUP,        STRANGER,                  false",
        "ORGANIZATION, FOUNDER,                   true",
        "ORGANIZATION, ADMIN_OF_THE_ORGANIZATION, true",
        "ORGANIZATION, STRANGER,                  false"
    })
    void thePageIsTold_whetherSomebodyCanBeInvited_andTheLinkIsForTheSamePeople(
            Kind kind, Person person, boolean expected) {
        String organization = leagues.createOrganization("Metro");
        String id = created(kind, organization);
        Account viewer = joined(person, kind, organization, id);

        if (kind != Kind.GROUP || person != Person.STRANGER) {
            assertThat(toldAboutInviting(viewer, kind, id)).isEqualTo(expected);
        }
        assertThat(succeeds(viewer, inviting(kind, id))).isEqualTo(expected);
        assertThat(succeeds(viewer, "shareInviteLink(in: { %sId: \"%s\" })".formatted(kind.query, id)))
                .isEqualTo(expected && kind != Kind.ORGANIZATION);
    }

    @ParameterizedTest
    @EnumSource
    void toAnArchivedOne_nobodyIsInvited(Kind kind) {
        String id = created(kind, leagues.createOrganization("Metro"));
        assertThat(succeeds(founder, kind.close.formatted(id))).isTrue();

        assertThat(toldAboutInviting(founder, kind, id)).isFalse();
        assertThat(succeeds(founder, inviting(kind, id))).isFalse();
    }

    private static boolean toldAboutInviting(Account viewer, Kind kind, String id) {
        return yes(
                viewer.tester()
                        .document("query { %s { can(action: INVITE) } }".formatted(kind.byId(id)))
                        .execute(),
                kind.query + ".can");
    }

    private String inviting(Kind kind, String id) {
        return "inviteMembers(in: { %sId: \"%s\" }, userIds: [\"%d\"])".formatted(kind.query, id, member.id());
    }

    private static List<Boolean> toldAboutTheTypedName(Account viewer, Kind kind, String id, String action) {
        return membersPage(viewer, kind, id, action)
                .path("community.members.edges[?(@.node.person.user == null)].node.can")
                .entityList(Boolean.class)
                .get();
    }

    private static GraphQlTester.Response membersPage(Account viewer, Kind kind, String id, String action) {
        return viewer.tester()
                .document("{ community: %s { members { edges { node { person { user { id } } can(action: %s) } } } } }"
                        .formatted(kind.byId(id), action))
                .execute();
    }

    private static boolean toldAboutAdding(Account viewer, Kind kind, String id) {
        return yes(
                viewer.tester()
                        .document("query { %s { can(action: ADD_MEMBER) } }".formatted(kind.byId(id)))
                        .execute(),
                kind.query + ".can");
    }

    private static String adding(Kind kind, String id) {
        return MemberTestFixtures.add(kind.query + "Id", id, "Kim", UUID.randomUUID());
    }

    private static boolean toldAboutLeaving(GraphQlTester viewer, Kind kind, String id) {
        return yes(
                viewer.document("query { %s { can(action: LEAVE) } }".formatted(kind.byId(id)))
                        .execute(),
                kind.query + ".can");
    }

    private static String leaving(Kind kind, String id) {
        return MemberTestFixtures.leave(kind.query + "Id", id);
    }

    private String created(Kind kind, String organization) {
        return switch (kind) {
            case LEAGUE -> leagues.createLeague(organization, "Hoops", "PUBLIC");
            case GROUP -> groups.createGroup("Pickup");
            case ORGANIZATION -> organization;
        };
    }

    private Account joined(Person person, Kind kind, String organization, String id) {
        return switch (person) {
            case FOUNDER -> founder;
            case STRANGER -> stranger;
            case MEMBER -> {
                if (kind == Kind.LEAGUE) {
                    leagues.addMember(id, member.tester(), member.id());
                } else {
                    groups.addMember(id, member.tester(), member.id());
                }
                yield member;
            }
            case ADMIN_OF_THE_ORGANIZATION -> {
                Account orgAdmin = account("com-org-admin");
                leagues.addOrgAdmin(organization, orgAdmin.tester(), orgAdmin.id());
                yield orgAdmin;
            }
        };
    }

    private static boolean told(GraphQlTester viewer, Kind kind, String id) {
        return yes(
                viewer.document("query { %s { %s } }".formatted(kind.byId(id), CAN_UPDATE))
                        .execute(),
                kind.query + ".can");
    }

    private static boolean yes(GraphQlTester.Response response, String path) {
        return response.path(path).entity(Boolean.class).get();
    }

    private static boolean succeeds(Account caller, String call) {
        String answer = (String) mutation(caller, call, "").get("__typename");
        assertThat(answer).matches("\\w+Response|" + REFUSED);
        return !answer.equals(REFUSED);
    }

    private static List<Object> listed(Account owner, Kind kind, String selection) {
        return owner.tester()
                .document("query { %s(first: 10) { edges { node { %s } } } }".formatted(kind.list, selection))
                .execute()
                .path(kind.list + ".edges")
                .entityList(Object.class)
                .get();
    }

    private Cost costOf(Runnable call) {
        clearInvocations(permissionService);
        long statements = StatementCounter.preparedStatements(call).count();
        return new Cost(
                statements, mockingDetails(permissionService).getInvocations().size());
    }
}
