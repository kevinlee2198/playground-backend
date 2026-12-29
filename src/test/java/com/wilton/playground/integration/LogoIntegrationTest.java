package com.wilton.playground.integration;

import static com.wilton.playground.integration.UploadTestFixtures.INPUT;
import static com.wilton.playground.integration.UploadTestFixtures.REFUSED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.wilton.playground.common.repository.AdvisoryLock;
import com.wilton.playground.resource.domain.FileFormat;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.service.ResourceService;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

class LogoIntegrationTest extends AbstractIntegrationTest {

    private static final String PNG = "image/png";
    private static final long SIZE = 1024;
    private static final String UNKNOWN_ID = "999999999";

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private S3Client s3Client;

    @Autowired
    private S3Presigner s3Presigner;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private AdvisoryLock advisoryLock;

    @MockitoSpyBean
    private ResourceService resourceService;

    private UploadTestFixtures fixtures;

    @BeforeEach
    void stubS3() {
        fixtures = new UploadTestFixtures(s3Client, s3Presigner, jdbcTemplate);
        fixtures.stubPresign();
        fixtures.stubObjectPresent();
    }

    @Test
    void noTableKeepsALogoResourceIdColumn() {
        Integer count = jdbcTemplate.queryForObject(
                "select count(*) from information_schema.columns"
                        + " where column_name = 'logo_resource_id' and table_schema = current_schema()",
                Integer.class);

        assertThat(count).isZero();
    }

    @Test
    void leagueAdmin_leagueLogo_getsUrl_rowIsLeagueOwned() {
        LeagueSetup setup = leagueSetup("lg-req-admin", "PUBLIC");
        HttpGraphQlTester admin = leagueAdmin(setup, "lg-req-admin-a");

        Map<String, Object> result = requestLogo(admin, leagueLogo(setup.leagueId()), PNG, SIZE);

        assertThat(result).containsEntry("__typename", "RequestUploadResponse");
        String resourceId = (String) result.get("resourceId");
        assertThat(fixtures.purpose(resourceId)).isEqualTo("LEAGUE_LOGO");
        assertThat(fixtures.ownerEntityId(resourceId)).isEqualTo(Long.valueOf(setup.leagueId()));
        assertThat(fixtures.key(resourceId)).startsWith("league/");
        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
    }

    @Test
    void orgAdmin_notMember_unlistedLeague_setsLogo() {
        LeagueSetup setup = leagueSetup("lg-req-orgadmin", "UNLISTED");
        HttpGraphQlTester orgAdmin = provisioned("lg-req-orgadmin-o");
        setup.leagues().addOrgAdmin(setup.orgId(), getCurrentUserId(orgAdmin));

        String resourceId = requestedLogo(orgAdmin, leagueLogo(setup.leagueId()));

        assertThat(confirm(orgAdmin, resourceId)).isEqualTo("ConfirmUploadResponse");
        assertThat(permanentLogoIds(UploadPurpose.LEAGUE_LOGO, setup.leagueId()))
                .containsExactly(resourceId);
    }

    @Test
    void leagueMember_notAdmin_returnsRefusedError_noRow() {
        LeagueSetup setup = leagueSetup("lg-req-member", "PUBLIC");
        HttpGraphQlTester member = leagueMember(setup, "lg-req-member-m");

        Map<String, Object> result = requestLogo(member, leagueLogo(setup.leagueId()), PNG, SIZE);

        assertThat(result).containsEntry("__typename", "RefusedError");
        assertThat(resourceRows()).isZero();
    }

    @Test
    void unreadableTargets_areRefusedLikeUnknownOnes() {
        LeagueSetup setup = leagueSetup("lg-req-oracle", "UNLISTED");
        GroupSetup group = groupSetup("lg-req-oracle-g");
        HttpGraphQlTester stranger = provisioned("lg-req-oracle-s");

        for (String target : List.of(
                leagueLogo(UNKNOWN_ID),
                leagueLogo(setup.leagueId()),
                groupLogo(UNKNOWN_ID),
                groupLogo(group.groupId()))) {
            assertThat(requestLogo(stranger, target, PNG, SIZE)).as(target).isEqualTo(REFUSED);
        }
        assertThat(resourceRows()).isZero();
    }

    @Test
    void groupMember_notAdmin_returnsRefusedError() {
        GroupSetup group = groupSetup("lg-req-gmember");
        HttpGraphQlTester member = groupMember(group, "lg-req-gmember-m");

        Map<String, Object> result = requestLogo(member, groupLogo(group.groupId()), PNG, SIZE);

        assertThat(result).containsEntry("__typename", "RefusedError");
        assertThat(resourceRows()).isZero();
    }

    @Test
    void nonOrgAdmin_organizationLogo_returnsRefusedError_noRow() {
        LeagueSetup setup = leagueSetup("lg-req-org-nonadmin", "PUBLIC");
        HttpGraphQlTester leagueAdmin = leagueAdmin(setup, "lg-req-org-nonadmin-a");
        HttpGraphQlTester stranger = provisioned("lg-req-org-nonadmin-s");

        assertThat(requestLogo(leagueAdmin, organizationLogo(setup.orgId()), PNG, SIZE))
                .containsEntry("__typename", "RefusedError");
        assertThat(requestLogo(stranger, organizationLogo(setup.orgId()), PNG, SIZE))
                .containsEntry("__typename", "RefusedError");
        assertThat(resourceRows()).isZero();
    }

    @Test
    void groupAdmin_and_orgAdmin_getUrls() {
        GroupSetup group = groupSetup("lg-req-gadmin");
        HttpGraphQlTester groupAdmin = groupAdmin(group, "lg-req-gadmin-a");
        LeagueSetup setup = leagueSetup("lg-req-oadmin", "PUBLIC");

        String groupResource = requestedLogo(groupAdmin, groupLogo(group.groupId()));
        String orgResource = requestedLogo(setup.creator(), organizationLogo(setup.orgId()));

        assertThat(fixtures.purpose(groupResource)).isEqualTo("GROUP_LOGO");
        assertThat(fixtures.ownerEntityId(groupResource)).isEqualTo(Long.valueOf(group.groupId()));
        assertThat(fixtures.purpose(orgResource)).isEqualTo("ORGANIZATION_LOGO");
        assertThat(fixtures.ownerEntityId(orgResource)).isEqualTo(Long.valueOf(setup.orgId()));
    }

    @Test
    void archivedLeague_group_and_organization_areRefused() {
        LeagueSetup setup = leagueSetup("lg-req-archived", "PUBLIC");
        GroupSetup group = groupSetup("lg-req-archived-g");
        HttpGraphQlTester creator = setup.creator();
        assertMutation(creator, "archiveLeague(leagueId: %s)".formatted(setup.leagueId()), "ArchiveLeagueResponse");
        assertMutation(
                creator,
                "archiveOrganization(organizationId: %s)".formatted(setup.orgId()),
                "ArchiveOrganizationResponse");
        assertMutation(group.creator(), "archiveGroup(groupId: %s)".formatted(group.groupId()), "ArchiveGroupResponse");

        List<Map<String, Object>> results = List.of(
                requestLogo(creator, leagueLogo(setup.leagueId()), PNG, SIZE),
                requestLogo(creator, organizationLogo(setup.orgId()), PNG, SIZE),
                requestLogo(group.creator(), groupLogo(group.groupId()), PNG, SIZE));

        assertThat(results).containsOnly(REFUSED);
        assertThat(resourceRows()).isZero();
    }

    @Test
    void pdf_and_gif_areInput() {
        LeagueSetup setup = leagueSetup("lg-req-type", "PUBLIC");

        for (String mimeType : List.of("application/pdf", "image/gif")) {
            assertThat(requestLogo(setup.creator(), leagueLogo(setup.leagueId()), mimeType, SIZE))
                    .as(mimeType)
                    .isEqualTo(INPUT);
        }
        assertThat(resourceRows()).isZero();
    }

    @Test
    void over2MiB_isInput() {
        LeagueSetup setup = leagueSetup("lg-req-size", "PUBLIC");

        assertThat(requestLogo(setup.creator(), leagueLogo(setup.leagueId()), PNG, 2 * 1024 * 1024 + 1))
                .isEqualTo(INPUT);
        assertThat(resourceRows()).isZero();
    }

    @Test
    void exactly2MiB_isAccepted() {
        LeagueSetup setup = leagueSetup("lg-req-limit", "PUBLIC");
        fixtures.stubPhoto(FileFormat.PNG, 2L * 1024 * 1024);

        Map<String, Object> result = requestLogo(setup.creator(), leagueLogo(setup.leagueId()), PNG, 2L * 1024 * 1024);

        assertThat(result).containsEntry("__typename", "RequestUploadResponse");
        assertThat(confirm(setup.creator(), (String) result.get("resourceId"))).isEqualTo("ConfirmUploadResponse");
    }

    @Test
    void jpeg_and_webp_areAccepted() {
        LeagueSetup setup = leagueSetup("lg-req-formats", "PUBLIC");

        fixtures.stubPhoto(FileFormat.JPEG, SIZE);
        String jpeg = requestLogoOfType(setup.creator(), leagueLogo(setup.leagueId()), "image/jpeg");
        assertThat(confirm(setup.creator(), jpeg)).isEqualTo("ConfirmUploadResponse");

        fixtures.stubPhoto(FileFormat.WEBP, SIZE);
        String webp = requestLogoOfType(setup.creator(), leagueLogo(setup.leagueId()), "image/webp");
        assertThat(confirm(setup.creator(), webp)).isEqualTo("ConfirmUploadResponse");

        assertThat(permanentLogoIds(UploadPurpose.LEAGUE_LOGO, setup.leagueId()))
                .containsExactly(webp);
    }

    @Test
    void admin_confirmsLeagueLogo_isPermanent() {
        LeagueSetup setup = leagueSetup("lg-conf-admin", "PUBLIC");
        String resourceId = requestedLogo(setup.creator(), leagueLogo(setup.leagueId()));

        assertThat(confirm(setup.creator(), resourceId)).isEqualTo("ConfirmUploadResponse");

        assertThat(fixtures.status(resourceId)).isEqualTo("PERMANENT");
        assertThat(permanentLogoIds(UploadPurpose.LEAGUE_LOGO, setup.leagueId()))
                .containsExactly(resourceId);
    }

    @Test
    void adminDemotedAfterRequest_confirm_returnsRefusedError_nothingVerified() {
        LeagueSetup setup = leagueSetup("lg-conf-demoted", "PUBLIC");
        HttpGraphQlTester admin = leagueAdmin(setup, "lg-conf-demoted-a");
        String resourceId = requestedLogo(admin, leagueLogo(setup.leagueId()));
        assertMutation(
                setup.creator(),
                "demoteFromLeagueAdmin(input: { leagueId: %s, userId: %d })"
                        .formatted(setup.leagueId(), getCurrentUserId(admin)),
                "DemoteFromLeagueAdminResponse");

        assertThat(confirm(admin, resourceId)).isEqualTo("RefusedError");

        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
        verify(s3Client, never()).headObject(any(HeadObjectRequest.class));
    }

    @Test
    void adminLeftGroupAfterRequest_confirm_returnsRefusedError() {
        GroupSetup group = groupSetup("lg-conf-left");
        HttpGraphQlTester admin = groupAdmin(group, "lg-conf-left-a");
        String resourceId = requestedLogo(admin, groupLogo(group.groupId()));
        assertMutation(admin, "leaveGroup(groupId: %s)".formatted(group.groupId()), "LeaveGroupResponse");

        assertThat(confirm(admin, resourceId)).isEqualTo("RefusedError");

        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
        verify(s3Client, never()).headObject(any(HeadObjectRequest.class));
    }

    @Test
    void groupAdminDemotedAfterRequest_confirm_returnsRefusedError_nothingVerified() {
        GroupSetup group = groupSetup("lg-conf-gdemoted");
        HttpGraphQlTester admin = groupAdmin(group, "lg-conf-gdemoted-a");
        String resourceId = requestedLogo(admin, groupLogo(group.groupId()));
        assertMutation(
                group.creator(),
                "demoteFromGroupAdmin(input: { groupId: %s, userId: %d })"
                        .formatted(group.groupId(), getCurrentUserId(admin)),
                "DemoteFromGroupAdminResponse");

        assertThat(confirm(admin, resourceId)).isEqualTo("RefusedError");

        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
        verify(s3Client, never()).headObject(any(HeadObjectRequest.class));
    }

    @Test
    void groupArchivedAfterRequest_confirm_isRefused_rowStaysRequested() {
        GroupSetup group = groupSetup("lg-conf-garchived");
        String resourceId = requestedLogo(group.creator(), groupLogo(group.groupId()));
        assertMutation(group.creator(), "archiveGroup(groupId: %s)".formatted(group.groupId()), "ArchiveGroupResponse");

        assertThat(confirm(group.creator(), resourceId)).isEqualTo("RefusedError");

        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
        verify(s3Client, never()).headObject(any(HeadObjectRequest.class));
    }

    @Test
    void nonAdminsPendingRow_confirm_returnsRefusedError() {
        LeagueSetup setup = leagueSetup("lg-conf-seeded-member", "PUBLIC");
        HttpGraphQlTester member = leagueMember(setup, "lg-conf-seeded-member-m");
        String resourceId = fixtures.seedPendingUpload(
                "LEAGUE_LOGO", Long.valueOf(setup.leagueId()), getCurrentUserId(member), FileFormat.PNG);

        assertThat(confirm(member, resourceId)).isEqualTo("RefusedError");

        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
    }

    @Test
    void nonMembersPendingRow_confirm_returnsRefusedError() {
        GroupSetup group = groupSetup("lg-conf-seeded-stranger");
        HttpGraphQlTester stranger = provisioned("lg-conf-seeded-stranger-s");
        String resourceId = fixtures.seedPendingUpload(
                "GROUP_LOGO", Long.valueOf(group.groupId()), getCurrentUserId(stranger), FileFormat.PNG);

        assertThat(confirm(stranger, resourceId)).isEqualTo("RefusedError");

        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
    }

    @Test
    void leagueArchivedAfterRequest_confirm_isRefused_rowStaysRequested() {
        LeagueSetup setup = leagueSetup("lg-conf-archived", "PUBLIC");
        String resourceId = requestedLogo(setup.creator(), leagueLogo(setup.leagueId()));
        assertMutation(
                setup.creator(), "archiveLeague(leagueId: %s)".formatted(setup.leagueId()), "ArchiveLeagueResponse");

        assertThat(confirm(setup.creator(), resourceId)).isEqualTo("RefusedError");

        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
        verify(s3Client, never()).headObject(any(HeadObjectRequest.class));
    }

    @Test
    void repeatedConfirm_answersTheUploaderWithTheSameLogo_evenOnceTheLeagueIsArchived() {
        LeagueSetup setup = leagueSetup("lg-twice", "PUBLIC");
        HttpGraphQlTester admin = leagueAdmin(setup, "lg-twice-a");
        String resourceId = requestedLogo(admin, leagueLogo(setup.leagueId()));

        Map<String, Object> first = fixtures.confirmedPicture(admin, resourceId);

        assertThat(first).containsEntry("__typename", "ConfirmUploadResponse");
        assertThat(fixtures.confirmedPicture(admin, resourceId)).isEqualTo(first);
        assertThat(fixtures.confirmedPicture(setup.creator(), resourceId)).isEqualTo(REFUSED);
        assertMutation(
                setup.creator(), "archiveLeague(leagueId: %s)".formatted(setup.leagueId()), "ArchiveLeagueResponse");
        assertThat(fixtures.confirmedPicture(admin, resourceId)).isEqualTo(first);
        assertThat(permanentLogoIds(UploadPurpose.LEAGUE_LOGO, setup.leagueId()))
                .containsExactly(resourceId);
    }

    @Test
    void repeatedConfirm_byAnAdminWhoWasDemotedAndStillSeesTheGroup_answersWithTheSameLogo() {
        GroupSetup group = groupSetup("lg-twice-demoted");
        HttpGraphQlTester admin = groupAdmin(group, "lg-twice-demoted-a");
        String resourceId = requestedLogo(admin, groupLogo(group.groupId()));
        Map<String, Object> first = fixtures.confirmedPicture(admin, resourceId);
        assertThat(first).containsEntry("__typename", "ConfirmUploadResponse");
        assertMutation(
                group.creator(),
                "demoteFromGroupAdmin(input: { groupId: %s, userId: %d })"
                        .formatted(group.groupId(), getCurrentUserId(admin)),
                "DemoteFromGroupAdminResponse");

        assertThat(fixtures.confirmedPicture(admin, resourceId)).isEqualTo(first);
    }

    @Test
    void repeatedConfirm_byAnAdminWhoLeftAndNoLongerSeesTheGroup_isRefused() {
        GroupSetup group = groupSetup("lg-twice-left");
        HttpGraphQlTester admin = groupAdmin(group, "lg-twice-left-a");
        String resourceId = confirmedLogo(admin, groupLogo(group.groupId()));
        assertMutation(admin, "leaveGroup(groupId: %s)".formatted(group.groupId()), "LeaveGroupResponse");

        assertThat(fixtures.confirmedPicture(admin, resourceId)).isEqualTo(REFUSED);

        assertThat(permanentLogoIds(UploadPurpose.GROUP_LOGO, group.groupId())).containsExactly(resourceId);
    }

    @Test
    void otherAdmin_confirmsSomeoneElsesPendingLogo_returnsRefusedError() {
        LeagueSetup setup = leagueSetup("lg-conf-other", "PUBLIC");
        HttpGraphQlTester admin = leagueAdmin(setup, "lg-conf-other-a");
        String resourceId = requestedLogo(admin, leagueLogo(setup.leagueId()));

        assertThat(confirm(setup.creator(), resourceId)).isEqualTo("RefusedError");

        assertThat(fixtures.status(resourceId)).isEqualTo("REQUESTED");
    }

    @Test
    void twoAdmins_confirmConcurrently_exactlyOneCurrentLogo() throws Exception {
        LeagueSetup setup = leagueSetup("lg-conf-race", "PUBLIC");
        HttpGraphQlTester admin1 = leagueAdmin(setup, "lg-conf-race-a1");
        HttpGraphQlTester admin2 = leagueAdmin(setup, "lg-conf-race-a2");
        String a = requestedLogo(admin1, leagueLogo(setup.leagueId()));
        String b = requestedLogo(admin2, leagueLogo(setup.leagueId()));
        String aKey = fixtures.key(a);

        List<String> typenames;
        try (GameRowLockGate gate = GameRowLockGate.forOwnerSlot(
                transactionManager,
                advisoryLock,
                jdbcTemplate,
                UploadPurpose.LEAGUE_LOGO,
                Long.valueOf(setup.leagueId()))) {
            typenames = gate.runInQueueOrder(() -> confirm(admin1, a), () -> confirm(admin2, b));
        }

        assertThat(typenames).containsExactly("ConfirmUploadResponse", "ConfirmUploadResponse");
        assertThat(permanentLogoIds(UploadPurpose.LEAGUE_LOGO, setup.leagueId()))
                .containsExactly(b);
        awaitEventPublicationsDrained();
        verify(s3Client, times(1)).deleteObject(argThat((DeleteObjectRequest r) -> aKey.equals(r.key())));
        verify(s3Client, times(1)).deleteObject(UploadTestFixtures.aStoredFile());
    }

    @Test
    void secondAdmin_deletesFirstAdminsLogo() {
        LeagueSetup setup = leagueSetup("lg-del-second", "PUBLIC");
        HttpGraphQlTester admin = leagueAdmin(setup, "lg-del-second-a");
        String resourceId = confirmedLogo(admin, leagueLogo(setup.leagueId()));
        String key = fixtures.key(resourceId);
        // When S3 is called, read on another thread, hence another connection: it sees the row gone only after commit.
        List<Integer> rowsVisibleAtDelete = new CopyOnWriteArrayList<>();
        awaitEventPublicationsDrained();
        doAnswer(invocation -> {
                    if (UploadTestFixtures.removesAStoredFile(invocation.getArgument(0))) {
                        rowsVisibleAtDelete.add(CompletableFuture.supplyAsync(() -> rowCount(resourceId))
                                .get(5, TimeUnit.SECONDS));
                    }
                    return DeleteObjectResponse.builder().build();
                })
                .when(s3Client)
                .deleteObject(any(DeleteObjectRequest.class));

        assertThat(remove(setup.creator(), resourceId)).isEqualTo("DeleteResourceResponse");

        assertThat(rowCount(resourceId)).isZero();
        awaitEventPublicationsDrained();
        verify(s3Client).deleteObject(argThat((DeleteObjectRequest r) -> key.equals(r.key())));
        assertThat(rowsVisibleAtDelete).containsExactly(0);
    }

    @Test
    void nonAdminMember_deleteLogo_returnsRefusedError_rowStays() {
        LeagueSetup setup = leagueSetup("lg-del-member", "PUBLIC");
        HttpGraphQlTester member = leagueMember(setup, "lg-del-member-m");
        String resourceId = confirmedLogo(setup.creator(), leagueLogo(setup.leagueId()));

        assertThat(remove(member, resourceId)).isEqualTo("RefusedError");

        assertThat(fixtures.status(resourceId)).isEqualTo("PERMANENT");
        awaitEventPublicationsDrained();
        verify(s3Client, never()).deleteObject(UploadTestFixtures.aStoredFile());
    }

    @Test
    void unreadableLogoDelete_isRefusedLikeAnUnknownOne() {
        GroupSetup group = groupSetup("lg-del-oracle");
        HttpGraphQlTester stranger = provisioned("lg-del-oracle-s");
        String resourceId = confirmedLogo(group.creator(), groupLogo(group.groupId()));

        assertThat(remove(stranger, resourceId)).isEqualTo("RefusedError");
        assertThat(remove(stranger, UNKNOWN_ID)).isEqualTo("RefusedError");
        assertThat(fixtures.status(resourceId)).isEqualTo("PERMANENT");
        awaitEventPublicationsDrained();
        verify(s3Client, never()).deleteObject(UploadTestFixtures.aStoredFile());
    }

    @Test
    void stranger_deletesUnlistedLeaguesLogo_returnsRefusedError_rowStays() {
        LeagueSetup setup = leagueSetup("lg-del-unlisted", "UNLISTED");
        HttpGraphQlTester stranger = provisioned("lg-del-unlisted-s");
        String resourceId = confirmedLogo(setup.creator(), leagueLogo(setup.leagueId()));

        assertThat(remove(stranger, resourceId)).isEqualTo("RefusedError");

        assertThat(fixtures.status(resourceId)).isEqualTo("PERMANENT");
        awaitEventPublicationsDrained();
        verify(s3Client, never()).deleteObject(UploadTestFixtures.aStoredFile());
    }

    @Test
    void orgAdmin_organizationLogo_roundTrip() {
        LeagueSetup setup = leagueSetup("lg-del-orgcycle", "PUBLIC");
        HttpGraphQlTester orgAdmin = setup.creator();

        String resourceId = confirmedLogo(orgAdmin, organizationLogo(setup.orgId()));

        assertThat(logoOf(orgAdmin, "organization", setup.orgId())).containsEntry("id", resourceId);
        assertThat(remove(orgAdmin, resourceId)).isEqualTo("DeleteResourceResponse");
        assertThat(logoOf(orgAdmin, "organization", setup.orgId())).isNull();
        assertThat(rowCount(resourceId)).isZero();
    }

    @Test
    void archivedLeague_admin_removesLogo() {
        LeagueSetup setup = leagueSetup("lg-del-archived", "PUBLIC");
        String resourceId = confirmedLogo(setup.creator(), leagueLogo(setup.leagueId()));
        assertMutation(
                setup.creator(), "archiveLeague(leagueId: %s)".formatted(setup.leagueId()), "ArchiveLeagueResponse");

        assertThat(remove(setup.creator(), resourceId)).isEqualTo("DeleteResourceResponse");

        assertThat(permanentLogoIds(UploadPurpose.LEAGUE_LOGO, setup.leagueId()))
                .isEmpty();
    }

    @Test
    void admin_setsReplacesAndRemovesLeagueLogo() {
        LeagueSetup setup = leagueSetup("lg-read-cycle", "PUBLIC");
        HttpGraphQlTester creator = setup.creator();
        String leagueId = setup.leagueId();
        String a = confirmedLogo(creator, leagueLogo(leagueId));
        String aKey = fixtures.key(a);

        assertThat(leagueLogoOf(creator, leagueId))
                .containsEntry("__typename", "ImageResource")
                .containsEntry("id", a);

        String b = confirmedLogo(creator, leagueLogo(leagueId));

        assertThat(leagueLogoOf(creator, leagueId)).containsEntry("id", b);
        assertThat(rowCount(a)).isZero();
        awaitEventPublicationsDrained();
        verify(s3Client).deleteObject(argThat((DeleteObjectRequest r) -> aKey.equals(r.key())));

        assertThat(remove(creator, b)).isEqualTo("DeleteResourceResponse");

        assertThat(leagueLogoOf(creator, leagueId)).isNull();
    }

    @Test
    void secondAdmin_replacesFirstAdminsLogo() {
        LeagueSetup setup = leagueSetup("lg-read-second", "PUBLIC");
        HttpGraphQlTester admin1 = leagueAdmin(setup, "lg-read-second-a1");
        HttpGraphQlTester admin2 = leagueAdmin(setup, "lg-read-second-a2");
        String a = confirmedLogo(admin1, leagueLogo(setup.leagueId()));

        String b = confirmedLogo(admin2, leagueLogo(setup.leagueId()));

        assertThat(leagueLogoOf(admin1, setup.leagueId())).containsEntry("id", b);
        assertThat(rowCount(a)).isZero();
    }

    @Test
    void groupLogo_and_organizationLogo_resolve() {
        GroupSetup group = groupSetup("lg-read-go");
        LeagueSetup setup = leagueSetup("lg-read-go-l", "PUBLIC");
        String groupResource = confirmedLogo(group.creator(), groupLogo(group.groupId()));
        String orgResource = confirmedLogo(setup.creator(), organizationLogo(setup.orgId()));

        assertThat(logoOf(group.creator(), "group", group.groupId())).containsEntry("id", groupResource);
        assertThat(logoOf(setup.creator(), "organization", setup.orgId())).containsEntry("id", orgResource);
        assertThat(leagueLogoOf(setup.creator(), setup.leagueId())).isNull();
    }

    @Test
    void logo_nullWhenUnset() {
        LeagueSetup setup = leagueSetup("lg-read-unset", "PUBLIC");
        GroupSetup group = groupSetup("lg-read-unset-g");

        assertThat(leagueLogoOf(setup.creator(), setup.leagueId())).isNull();
        assertThat(logoOf(setup.creator(), "organization", setup.orgId())).isNull();
        assertThat(logoOf(group.creator(), "group", group.groupId())).isNull();
    }

    @Test
    void archivedLeague_keepsShowingItsLogo() {
        LeagueSetup setup = leagueSetup("lg-read-archived", "PUBLIC");
        String resourceId = confirmedLogo(setup.creator(), leagueLogo(setup.leagueId()));
        assertMutation(
                setup.creator(), "archiveLeague(leagueId: %s)".formatted(setup.leagueId()), "ArchiveLeagueResponse");

        assertThat(leagueLogoOf(setup.creator(), setup.leagueId())).containsEntry("id", resourceId);
    }

    @Test
    void archivedOrganization_keepsShowingItsLogo() {
        LeagueSetup setup = leagueSetup("lg-read-archived-org", "PUBLIC");
        String resourceId = confirmedLogo(setup.creator(), organizationLogo(setup.orgId()));
        assertMutation(
                setup.creator(),
                "archiveOrganization(organizationId: %s)".formatted(setup.orgId()),
                "ArchiveOrganizationResponse");

        assertThat(logoOf(setup.creator(), "organization", setup.orgId())).containsEntry("id", resourceId);
    }

    @Test
    void ownerLogo_resolvesThroughInviteLinkOwner() {
        LeagueSetup setup = leagueSetup("lg-read-link", "PUBLIC");
        GroupSetup group = groupSetup("lg-read-link-g");
        String leagueResource = confirmedLogo(setup.creator(), leagueLogo(setup.leagueId()));
        String groupResource = confirmedLogo(group.creator(), groupLogo(group.groupId()));

        assertThat(inviteLinkOwnerLogoId(setup.creator(), "leagueId", setup.leagueId()))
                .isEqualTo(leagueResource);
        assertThat(inviteLinkOwnerLogoId(group.creator(), "groupId", group.groupId()))
                .isEqualTo(groupResource);
    }

    @Test
    void ownerLogo_throughInvitationOwner_dispatchesAndBatchesOneLookupPerType() {
        LeagueSetup setup = leagueSetup("lg-read-batch", "PUBLIC");
        HttpGraphQlTester admin = setup.creator();
        String leagueWithLogo = setup.leagueId();
        String leagueWithout = setup.leagues().createLeague(setup.orgId(), "lg-read-batch League 2", "PUBLIC");
        GroupTestFixtures groups = new GroupTestFixtures(admin);
        String groupWithLogo = groups.createGroup("lg-read-batch Group 1");
        String groupWithout = groups.createGroup("lg-read-batch Group 2");
        String leagueResource = confirmedLogo(admin, leagueLogo(leagueWithLogo));
        String groupResource = confirmedLogo(admin, groupLogo(groupWithLogo));
        HttpGraphQlTester invitee = provisioned("lg-read-batch-i");
        Long inviteeId = getCurrentUserId(invitee);
        sendInvitation(admin, "leagueId", leagueWithLogo, inviteeId);
        sendInvitation(admin, "leagueId", leagueWithout, inviteeId);
        String groupInvitation1 = sendInvitation(admin, "groupId", groupWithLogo, inviteeId);
        String groupInvitation2 = sendInvitation(admin, "groupId", groupWithout, inviteeId);
        awaitNotificationCount(invitee, 4);
        acceptInvitation(invitee, groupInvitation1);
        acceptInvitation(invitee, groupInvitation2);
        clearInvocations(resourceService);

        Map<String, String> logoByOwner = ownerLogosFromNotifications(invitee);

        assertThat(logoByOwner)
                .containsEntry("League:" + leagueWithLogo, leagueResource)
                .containsEntry("League:" + leagueWithout, null)
                .containsEntry("Group:" + groupWithLogo, groupResource)
                .containsEntry("Group:" + groupWithout, null)
                .hasSize(4);
        verify(resourceService, times(1))
                .getCurrentByOwners(
                        eq(UploadPurpose.LEAGUE_LOGO),
                        argThat(ids -> Set.copyOf(ids)
                                .equals(Set.of(Long.valueOf(leagueWithLogo), Long.valueOf(leagueWithout)))));
        verify(resourceService, times(1))
                .getCurrentByOwners(
                        eq(UploadPurpose.GROUP_LOGO),
                        argThat(ids -> Set.copyOf(ids)
                                .equals(Set.of(Long.valueOf(groupWithLogo), Long.valueOf(groupWithout)))));
    }

    @Test
    void logoReplaceQueuedFirst_removeIsRefused_newIsCurrent() throws Exception {
        LeagueSetup setup = leagueSetup("lg-race-replace", "PUBLIC");
        HttpGraphQlTester admin1 = leagueAdmin(setup, "lg-race-replace-a1");
        HttpGraphQlTester admin2 = leagueAdmin(setup, "lg-race-replace-a2");
        String p = confirmedLogo(admin1, leagueLogo(setup.leagueId()));
        String a = requestedLogo(admin2, leagueLogo(setup.leagueId()));

        List<String> typenames = raceOnLeagueSlot(setup, () -> confirm(admin2, a), () -> remove(admin1, p));

        assertThat(typenames).containsExactly("ConfirmUploadResponse", "RefusedError");
        assertThat(leagueLogoOf(admin1, setup.leagueId())).containsEntry("id", a);
    }

    @Test
    void logoRemoveQueuedFirst_removeSucceeds_replaceStillPromotes() throws Exception {
        LeagueSetup setup = leagueSetup("lg-race-remove", "PUBLIC");
        HttpGraphQlTester admin1 = leagueAdmin(setup, "lg-race-remove-a1");
        HttpGraphQlTester admin2 = leagueAdmin(setup, "lg-race-remove-a2");
        String p = confirmedLogo(admin1, leagueLogo(setup.leagueId()));
        String a = requestedLogo(admin2, leagueLogo(setup.leagueId()));

        List<String> typenames = raceOnLeagueSlot(setup, () -> remove(admin1, p), () -> confirm(admin2, a));

        assertThat(typenames).containsExactly("DeleteResourceResponse", "ConfirmUploadResponse");
        assertThat(leagueLogoOf(admin1, setup.leagueId())).containsEntry("id", a);
    }

    private List<String> raceOnLeagueSlot(LeagueSetup setup, Callable<String> first, Callable<String> second)
            throws Exception {
        try (GameRowLockGate gate = GameRowLockGate.forOwnerSlot(
                transactionManager,
                advisoryLock,
                jdbcTemplate,
                UploadPurpose.LEAGUE_LOGO,
                Long.valueOf(setup.leagueId()))) {
            return gate.runInQueueOrder(first, second);
        }
    }

    private Map<String, Object> leagueLogoOf(HttpGraphQlTester t, String leagueId) {
        return logoOf(t, "league", leagueId);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> logoOf(HttpGraphQlTester t, String root, String id) {
        String argument = root.equals("league") ? "idOrSlug" : "id";
        Map<String, Object> owner = t.document(
                        "query { %s(%s: \"%s\") { logo { __typename id } } }".formatted(root, argument, id))
                .execute()
                .errors()
                .verify()
                .path(root)
                .entity(Map.class)
                .get();
        return (Map<String, Object>) owner.get("logo");
    }

    private static String inviteLinkOwnerLogoId(HttpGraphQlTester admin, String ownerField, String ownerId) {
        return admin.document("""
                        mutation { createInviteLink(input: { owner: { %s: %s } }) {
                          ... on CreateInviteLinkResponse { inviteLink { owner { logo { id } } } }
                        } }
                        """.formatted(ownerField, ownerId))
                .execute()
                .errors()
                .verify()
                .path("createInviteLink.inviteLink.owner.logo.id")
                .entity(String.class)
                .get();
    }

    private static String sendInvitation(HttpGraphQlTester admin, String ownerField, String ownerId, Long inviteeId) {
        return admin.document("""
                        mutation { sendInvitations(input: {
                          owner: { %s: %s }, recipients: [{ userId: %d }]
                        }) { ... on SendInvitationsResponse { invitations { id } } } }
                        """.formatted(ownerField, ownerId, inviteeId))
                .execute()
                .errors()
                .verify()
                .path("sendInvitations.invitations[0].id")
                .entity(String.class)
                .get();
    }

    private static void acceptInvitation(HttpGraphQlTester t, String invitationId) {
        assertMutation(
                t, "acceptInvitation(input: { invitationId: %s })".formatted(invitationId), "AcceptInvitationResponse");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, String> ownerLogosFromNotifications(HttpGraphQlTester invitee) {
        List<Map<String, Object>> edges = invitee.document("""
                        query { notifications(first: 10) { edges { node {
                          ... on InvitationReceivedNotification { invitation { owner { __typename id logo { id } } } }
                        } } } }
                        """)
                .execute()
                .errors()
                .verify()
                .path("notifications.edges")
                .entityList(new ParameterizedTypeReference<Map<String, Object>>() {})
                .get();
        Map<String, String> logoByOwner = new HashMap<>();
        for (Map<String, Object> edge : edges) {
            Map<String, Object> node = (Map<String, Object>) edge.get("node");
            Map<String, Object> invitation = node == null ? null : (Map<String, Object>) node.get("invitation");
            Map<String, Object> owner = invitation == null ? null : (Map<String, Object>) invitation.get("owner");
            if (owner != null) {
                Map<String, Object> logo = (Map<String, Object>) owner.get("logo");
                logoByOwner.put(
                        owner.get("__typename") + ":" + owner.get("id"), logo == null ? null : (String) logo.get("id"));
            }
        }
        return logoByOwner;
    }

    private record LeagueSetup(HttpGraphQlTester creator, LeagueTestFixtures leagues, String orgId, String leagueId) {}

    private record GroupSetup(HttpGraphQlTester creator, GroupTestFixtures groups, String groupId) {}

    private LeagueSetup leagueSetup(String prefix, String visibility) {
        HttpGraphQlTester creator = provisioned(prefix + "-c");
        LeagueTestFixtures leagues = new LeagueTestFixtures(creator);
        String orgId = leagues.createOrganization(prefix + " Org");
        String leagueId = leagues.createLeague(orgId, prefix + " League", visibility);
        return new LeagueSetup(creator, leagues, orgId, leagueId);
    }

    private GroupSetup groupSetup(String prefix) {
        HttpGraphQlTester creator = provisioned(prefix + "-c");
        GroupTestFixtures groups = new GroupTestFixtures(creator);
        return new GroupSetup(creator, groups, groups.createGroup(prefix + " Group"));
    }

    private HttpGraphQlTester leagueMember(LeagueSetup setup, String sub) {
        HttpGraphQlTester member = provisioned(sub);
        setup.leagues().addMember(setup.leagueId(), member, getCurrentUserId(member));
        return member;
    }

    private HttpGraphQlTester leagueAdmin(LeagueSetup setup, String sub) {
        HttpGraphQlTester admin = leagueMember(setup, sub);
        setup.leagues().promoteToAdmin(setup.leagueId(), getCurrentUserId(admin));
        return admin;
    }

    private HttpGraphQlTester groupMember(GroupSetup group, String sub) {
        HttpGraphQlTester member = provisioned(sub);
        group.groups().addGroupMember(group.groupId(), getCurrentUserId(member));
        return member;
    }

    private HttpGraphQlTester groupAdmin(GroupSetup group, String sub) {
        HttpGraphQlTester admin = groupMember(group, sub);
        group.groups().promoteToGroupAdmin(group.groupId(), getCurrentUserId(admin));
        return admin;
    }

    private HttpGraphQlTester provisioned(String sub) {
        HttpGraphQlTester tester = authenticatedTester(sub);
        provisionUser(tester);
        return tester;
    }

    private static String leagueLogo(String leagueId) {
        return "leagueLogo: { leagueId: %s }".formatted(leagueId);
    }

    private static String groupLogo(String groupId) {
        return "groupLogo: { groupId: %s }".formatted(groupId);
    }

    private static String organizationLogo(String organizationId) {
        return "organizationLogo: { organizationId: %s }".formatted(organizationId);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> requestLogo(HttpGraphQlTester t, String contextLiteral, String mimeType, long size) {
        return t.document("""
                        mutation($mimeType: String!, $size: Long!) {
                          requestUpload(input: {
                            mimeType: $mimeType, size: $size, context: { %s }
                          }) {
                            __typename
                            ... on RequestUploadResponse { resourceId }
                            ... on Error { message }
                          }
                        }
                        """.formatted(contextLiteral))
                .variable("mimeType", mimeType)
                .variable("size", size)
                .execute()
                .errors()
                .verify()
                .path("requestUpload")
                .entity(Map.class)
                .get();
    }

    private String requestLogoOfType(HttpGraphQlTester t, String contextLiteral, String mimeType) {
        Map<String, Object> result = requestLogo(t, contextLiteral, mimeType, SIZE);
        assertThat(result).containsEntry("__typename", "RequestUploadResponse");
        return (String) result.get("resourceId");
    }

    private String requestedLogo(HttpGraphQlTester t, String contextLiteral) {
        Map<String, Object> result = requestLogo(t, contextLiteral, PNG, SIZE);
        assertThat(result).containsEntry("__typename", "RequestUploadResponse");
        return (String) result.get("resourceId");
    }

    private String confirmedLogo(HttpGraphQlTester t, String contextLiteral) {
        String resourceId = requestedLogo(t, contextLiteral);
        assertThat(confirm(t, resourceId)).isEqualTo("ConfirmUploadResponse");
        return resourceId;
    }

    private String confirm(HttpGraphQlTester t, String resourceId) {
        return fixtures.typename(t, "confirmUpload", "resourceId: " + resourceId);
    }

    private String remove(HttpGraphQlTester t, String resourceId) {
        return fixtures.typename(t, "deleteResource", "resourceId: " + resourceId);
    }

    private static void assertMutation(HttpGraphQlTester t, String call, String expectedTypename) {
        t.document("mutation { result: %s { __typename } }".formatted(call))
                .execute()
                .errors()
                .verify()
                .path("result.__typename")
                .entity(String.class)
                .isEqualTo(expectedTypename);
    }

    private List<String> permanentLogoIds(UploadPurpose purpose, String ownerId) {
        return jdbcTemplate.queryForList(
                "select id::text from resource_metadata"
                        + " where purpose = ? and owner_entity_id = ? and resource_status = 'PERMANENT'",
                String.class,
                purpose.name(),
                Long.valueOf(ownerId));
    }

    private int rowCount(String resourceId) {
        return jdbcTemplate.queryForObject(
                "select count(*) from resource_metadata where id = ?", Integer.class, Long.valueOf(resourceId));
    }

    private int resourceRows() {
        return jdbcTemplate.queryForObject("select count(*) from resource_metadata", Integer.class);
    }
}
