package com.wilton.playground.resource.domain;

import static com.wilton.playground.resource.domain.FileFormat.GIF;
import static com.wilton.playground.resource.domain.FileFormat.JPEG;
import static com.wilton.playground.resource.domain.FileFormat.MP4;
import static com.wilton.playground.resource.domain.FileFormat.PNG;
import static com.wilton.playground.resource.domain.FileFormat.WEBM;
import static com.wilton.playground.resource.domain.FileFormat.WEBP;
import static com.wilton.playground.resource.domain.UploadPurpose.CHAT_MEDIA;
import static com.wilton.playground.resource.domain.UploadPurpose.GAME_MEDIA;
import static com.wilton.playground.resource.domain.UploadPurpose.GROUP_LOGO;
import static com.wilton.playground.resource.domain.UploadPurpose.LEAGUE_LOGO;
import static com.wilton.playground.resource.domain.UploadPurpose.ORGANIZATION_LOGO;
import static com.wilton.playground.resource.domain.UploadPurpose.USER_PROFILE_PICTURE;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.EnumSet;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

class UploadPolicyTest {

    private static final long MIB = 1024L * 1024;
    private static final Set<UploadPurpose> LOGOS = EnumSet.of(LEAGUE_LOGO, GROUP_LOGO, ORGANIZATION_LOGO);

    @Test
    void fromMime_acceptsEachCanonicalType() {
        assertThat(FileFormat.fromMime("image/jpeg")).contains(JPEG);
        assertThat(FileFormat.fromMime("image/png")).contains(PNG);
        assertThat(FileFormat.fromMime("image/webp")).contains(WEBP);
        assertThat(FileFormat.fromMime("image/gif")).contains(GIF);
        assertThat(FileFormat.fromMime("video/mp4")).contains(MP4);
        assertThat(FileFormat.fromMime("video/quicktime")).contains(FileFormat.QUICKTIME);
        assertThat(FileFormat.fromMime("video/webm")).contains(WEBM);
        assertThat(FileFormat.values()).hasSize(7);
    }

    @ParameterizedTest
    @CsvSource({
        "image/jpg, JPEG",
        "IMAGE/PNG, PNG",
        "'image/png; charset=x', PNG",
        "' image/webp ', WEBP",
        "video/x-m4v, MP4"
    })
    void fromMime_normalizesAndAcceptsAliases(String mime, FileFormat expected) {
        assertThat(FileFormat.fromMime(mime)).contains(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"image/svg+xml", "image/heic", "application/pdf", "", "image/", ";"})
    void fromMime_rejectsEverythingElse(String mime) {
        assertThat(FileFormat.fromMime(mime)).isEmpty();
    }

    @Test
    void fromMime_rejectsNull() {
        assertThat(FileFormat.fromMime(null)).isEmpty();
    }

    @Test
    void formats_haveExpectedExtensionAndCategory() {
        assertThat(JPEG.extension()).isEqualTo("jpg");
        assertThat(PNG.extension()).isEqualTo("png");
        assertThat(WEBP.extension()).isEqualTo("webp");
        assertThat(GIF.extension()).isEqualTo("gif");
        assertThat(MP4.extension()).isEqualTo("mp4");
        assertThat(FileFormat.QUICKTIME.extension()).isEqualTo("mov");
        assertThat(WEBM.extension()).isEqualTo("webm");
        assertThat(JPEG.category()).isEqualTo(FileFormat.Category.IMAGE);
        assertThat(PNG.category()).isEqualTo(FileFormat.Category.IMAGE);
        assertThat(WEBP.category()).isEqualTo(FileFormat.Category.IMAGE);
        assertThat(GIF.category()).isEqualTo(FileFormat.Category.IMAGE);
        assertThat(MP4.category()).isEqualTo(FileFormat.Category.VIDEO);
        assertThat(FileFormat.QUICKTIME.category()).isEqualTo(FileFormat.Category.VIDEO);
        assertThat(WEBM.category()).isEqualTo(FileFormat.Category.VIDEO);
    }

    @Test
    void keyPrefixes_matchProductDecision() {
        assertThat(USER_PROFILE_PICTURE.keyPrefix()).isEqualTo("user");
        assertThat(GAME_MEDIA.keyPrefix()).isEqualTo("game");
        assertThat(CHAT_MEDIA.keyPrefix()).isEqualTo("chat");
        assertThat(LEAGUE_LOGO.keyPrefix()).isEqualTo("league");
        assertThat(GROUP_LOGO.keyPrefix()).isEqualTo("group");
        assertThat(ORGANIZATION_LOGO.keyPrefix()).isEqualTo("organization");
    }

    @Test
    void profilePicture_allowsStillImagesOnly() {
        assertStillImagesOnly(USER_PROFILE_PICTURE);
    }

    @Test
    void logos_allowStillImagesOnly() {
        LOGOS.forEach(UploadPolicyTest::assertStillImagesOnly);
    }

    @ParameterizedTest
    @EnumSource(FileFormat.class)
    void gameAndChat_allowEveryFormat(FileFormat format) {
        assertThat(GAME_MEDIA.allows(format)).isTrue();
        assertThat(CHAT_MEDIA.allows(format)).isTrue();
    }

    @Test
    void limits_matchProductDecision() {
        assertThat(USER_PROFILE_PICTURE.maxBytes(JPEG)).isEqualTo(5L * MIB);
        assertThat(LEAGUE_LOGO.maxBytes(PNG)).isEqualTo(2L * MIB);
        assertThat(GROUP_LOGO.maxBytes(PNG)).isEqualTo(2L * MIB);
        assertThat(ORGANIZATION_LOGO.maxBytes(PNG)).isEqualTo(2L * MIB);
        assertThat(GAME_MEDIA.maxBytes(WEBP)).isEqualTo(10L * MIB);
        assertThat(GAME_MEDIA.maxBytes(GIF)).isEqualTo(10L * MIB);
        assertThat(CHAT_MEDIA.maxBytes(WEBP)).isEqualTo(10L * MIB);
        assertThat(GAME_MEDIA.maxBytes(MP4)).isEqualTo(100L * MIB);
        assertThat(CHAT_MEDIA.maxBytes(WEBM)).isEqualTo(100L * MIB);
        assertThat(USER_PROFILE_PICTURE.maxBytes(MP4)).isZero();
        assertThat(LEAGUE_LOGO.maxBytes(MP4)).isZero();
        assertThat(GROUP_LOGO.maxBytes(FileFormat.QUICKTIME)).isZero();
        assertThat(ORGANIZATION_LOGO.maxBytes(WEBM)).isZero();
    }

    @Test
    void confirmedGenerically_isFalseOnlyForGameAndChat() {
        for (UploadPurpose purpose : UploadPurpose.values()) {
            boolean gameOrChat = purpose == GAME_MEDIA || purpose == CHAT_MEDIA;
            assertThat(purpose.confirmedGenerically()).as(purpose.name()).isEqualTo(!gameOrChat);
        }
    }

    @Test
    void isLogo_isTrueOnlyForTheThreeLogoPurposes() {
        for (UploadPurpose purpose : UploadPurpose.values()) {
            assertThat(purpose.isLogo()).as(purpose.name()).isEqualTo(LOGOS.contains(purpose));
        }
    }

    @Test
    void single_isTrueForProfilePictureAndLogosOnly() {
        for (UploadPurpose purpose : UploadPurpose.values()) {
            boolean singleFile = purpose == USER_PROFILE_PICTURE || LOGOS.contains(purpose);
            assertThat(purpose.single()).as(purpose.name()).isEqualTo(singleFile);
        }
    }

    @Test
    void slotKey_isPurposeColonOwner() {
        assertThat(USER_PROFILE_PICTURE.slotKey(7L)).isEqualTo("USER_PROFILE_PICTURE:7");
        assertThat(LEAGUE_LOGO.slotKey(42L)).isEqualTo("LEAGUE_LOGO:42");
    }

    private static void assertStillImagesOnly(UploadPurpose purpose) {
        assertThat(purpose.allows(JPEG)).isTrue();
        assertThat(purpose.allows(PNG)).isTrue();
        assertThat(purpose.allows(WEBP)).isTrue();
        assertThat(purpose.allows(GIF)).isFalse();
        assertThat(purpose.allows(MP4)).isFalse();
        assertThat(purpose.allows(WEBM)).isFalse();
        assertThat(purpose.allows(FileFormat.QUICKTIME)).isFalse();
    }
}
