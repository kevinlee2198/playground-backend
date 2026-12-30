package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ReportedFilesIntegrationTest extends AbstractReportIntegrationTest {

    private String game;
    private String token;

    @BeforeEach
    void logAGame() {
        game = loggedGame();
        token = tokenOf(author, game);
    }

    private void assertHasNoRow(Upload upload) {
        assertThat(jdbcTemplate.queryForObject(
                        "select count(*) from resource_metadata where id = ?",
                        Integer.class,
                        Long.valueOf(upload.resourceId())))
                .isZero();
    }

    @Test
    void aReportedPicture_staysInStorageWhenItIsDeleted_andAnotherOneDoesNot() {
        Upload reported = addPicture(author, game);
        Upload other = addPicture(author, game);
        assertReported(reporter, report("gameMediaId: " + reported.id(), withToken(token)));

        for (Upload picture : new Upload[] {reported, other}) {
            assertThat(mutationTypename(author, "deleteGameMedia(input: { id: %s })".formatted(picture.id())))
                    .isEqualTo("DeleteGameMediaResponse");
            assertHasNoRow(picture);
        }

        assertThat(isStored(reported)).isTrue();
        assertThat(isStored(other)).isFalse();
    }

    @Test
    void thePictureOfAReportedMessage_staysInStorageWhenItIsDeleted_andAnotherOneDoesNot() {
        String chat = createChat("Friday", reporter);
        Upload other = sendPicture(author, chat, "One");
        Upload reported = sendPicture(author, chat, "Two");
        assertReported(reporter, report("chatMessageId: " + reported.id()));

        for (Upload picture : new Upload[] {reported, other}) {
            assertThat(mutationTypename(author, "deleteChatMessage(input: { id: %s })".formatted(picture.id())))
                    .isEqualTo("DeleteChatMessageResponse");
            assertHasNoRow(picture);
        }

        assertThat(isStored(reported)).isTrue();
        assertThat(isStored(other)).isFalse();
    }

    @Test
    void aReportedPersonsPicture_staysInStorageWhenTheySetAnother_andTheOtherOneDoesNot() {
        Upload reported = setProfilePicture(author);
        assertReported(reporter, report("userId: " + author.id()));

        Upload other = setProfilePicture(author);
        assertHasNoRow(reported);
        setProfilePicture(author);

        assertThat(isStored(reported)).isTrue();
        assertThat(isStored(other)).isFalse();
    }

    @Test
    void aReportedPersonsPicture_staysInStorageWhenTheyRemoveIt() {
        Upload reported = setProfilePicture(author);
        assertReported(reporter, report("userId: " + author.id()));

        assertThat(fixtures.typename(author.tester(), "deleteResource", "resourceId: " + reported.resourceId()))
                .isEqualTo("DeleteResourceResponse");

        assertHasNoRow(reported);
        assertThat(isStored(reported)).isTrue();
    }

    @Test
    void deletingAGame_deletesItsPictures_butNotAReportedOne() {
        Upload reported = addPicture(author, game);
        Upload other = addPicture(author, game);
        assertReported(reporter, report("gameMediaId: " + reported.id(), withToken(token)));

        assertThat(mutationTypename(author, "deleteGame(input: { id: %s })".formatted(game)))
                .isEqualTo("DeleteGameResponse");

        assertHasNoRow(reported);
        assertHasNoRow(other);
        assertThat(isStored(reported)).isTrue();
        assertThat(isStored(other)).isFalse();
    }
}
