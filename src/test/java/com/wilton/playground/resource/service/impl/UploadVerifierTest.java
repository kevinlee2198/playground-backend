package com.wilton.playground.resource.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.wilton.playground.resource.domain.FileFormat;
import com.wilton.playground.resource.domain.ResourceMetadata;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.domain.UploadRejectionReason;
import com.wilton.playground.resource.service.S3StorageClient;
import com.wilton.playground.resource.service.UploadRejectedException;
import com.wilton.playground.resource.service.dto.StoredObject;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.core.exception.SdkClientException;

@ExtendWith(MockitoExtension.class)
class UploadVerifierTest {
    private static final String KEY = "game/1/abc.jpg";
    private static final String ETAG = "\"e1\"";

    @Mock
    private S3StorageClient s3;

    private UploadVerifier verifier;

    @BeforeEach
    void setUp() {
        verifier = new UploadVerifier(s3, new FormatSniffer());
    }

    private ResourceMetadata pending(UploadPurpose purpose, String mimeType, long size) {
        ResourceMetadata pending = new ResourceMetadata();
        pending.setId(7L);
        pending.setPurpose(purpose);
        pending.setKey(KEY);
        pending.setMimeType(mimeType);
        pending.setSize(size);
        return pending;
    }

    private void stored(byte[] bytes) {
        when(s3.head(KEY)).thenReturn(Optional.of(new StoredObject(bytes.length, ETAG)));
        when(s3.readPrefix(KEY, ETAG, FormatSniffer.WINDOW_BYTES)).thenReturn(bytes);
    }

    private ResourceMetadata pendingFor(UploadPurpose purpose, String mimeType, byte[] bytes) {
        return pending(purpose, mimeType, bytes.length);
    }

    @Test
    void missingObject_isNotUploaded_deletesNothing() {
        when(s3.head(KEY)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> verifier.verify(pending(UploadPurpose.GAME_MEDIA, "image/png", 10)))
                .isInstanceOfSatisfying(
                        UploadRejectedException.class,
                        e -> assertThat(e.getReason()).isEqualTo(UploadRejectionReason.NOT_UPLOADED));

        verify(s3, never()).deleteRejectedObject(any());
        verify(s3, never()).readPrefix(anyString(), anyString(), anyInt());
    }

    @Test
    void pngDeclaredPng_isAccepted() {
        byte[] png = SniffFixtures.png();
        stored(png);

        UploadVerifier.VerifiedUpload result = verifier.verify(pendingFor(UploadPurpose.GAME_MEDIA, "image/png", png));

        assertThat(result).isEqualTo(new UploadVerifier.VerifiedUpload(FileFormat.PNG, png.length));
    }

    @Test
    void pngDeclaredJpeg_isAcceptedAsPng() {
        byte[] png = SniffFixtures.png();
        stored(png);

        UploadVerifier.VerifiedUpload result =
                verifier.verify(pendingFor(UploadPurpose.USER_PROFILE_PICTURE, "image/jpeg", png));

        assertThat(result.format()).isEqualTo(FileFormat.PNG);
        verify(s3, never()).deleteRejectedObject(any());
    }

    @Test
    void apngDeclaredPng_onProfilePicture_isAcceptedAsPng() {
        byte[] apng = SniffFixtures.apng();
        stored(apng);

        UploadVerifier.VerifiedUpload result =
                verifier.verify(pendingFor(UploadPurpose.USER_PROFILE_PICTURE, "image/png", apng));

        assertThat(result.format()).isEqualTo(FileFormat.PNG);
    }

    @Test
    void quicktimeDeclaredMp4_onGameMedia_isAcceptedAsQuicktime() {
        byte[] mov = SniffFixtures.ftyp("qt  ", "qt  ");
        stored(mov);

        UploadVerifier.VerifiedUpload result = verifier.verify(pendingFor(UploadPurpose.GAME_MEDIA, "video/mp4", mov));

        assertThat(result.format()).isEqualTo(FileFormat.QUICKTIME);
    }

    @Test
    void htmlDeclaredJpeg_isContentMismatch_deletesTheObject() {
        byte[] html = SniffFixtures.html();
        stored(html);

        assertContentMismatch(pendingFor(UploadPurpose.GAME_MEDIA, "image/jpeg", html));

        verify(s3).deleteRejectedObject(KEY);
    }

    @Test
    void heicDeclaredJpeg_onProfilePicture_isContentMismatch() {
        byte[] heic = SniffFixtures.heic();
        stored(heic);

        assertContentMismatch(pendingFor(UploadPurpose.USER_PROFILE_PICTURE, "image/jpeg", heic));

        verify(s3).deleteRejectedObject(KEY);
    }

    @Test
    void gifBytes_onProfilePicture_isContentMismatch() {
        byte[] gif = SniffFixtures.gif();
        stored(gif);

        assertContentMismatch(pendingFor(UploadPurpose.USER_PROFILE_PICTURE, "image/jpeg", gif));

        verify(s3).deleteRejectedObject(KEY);
    }

    @Test
    void videoBytesDeclaredImage_onGameMedia_isContentMismatch() {
        byte[] mp4 = SniffFixtures.ftyp("isom", "isom");
        stored(mp4);

        assertContentMismatch(pendingFor(UploadPurpose.GAME_MEDIA, "image/png", mp4));

        verify(s3).deleteRejectedObject(KEY);
    }

    @Test
    void sizeDiffersFromDeclared_isContentMismatch_deletesTheObject() {
        byte[] png = SniffFixtures.png();
        when(s3.head(KEY)).thenReturn(Optional.of(new StoredObject(png.length, ETAG)));

        assertContentMismatch(pending(UploadPurpose.GAME_MEDIA, "image/png", png.length + 1L));

        verify(s3).deleteRejectedObject(KEY);
        verify(s3, never()).readPrefix(anyString(), anyString(), anyInt());
    }

    @Test
    void deleteFailure_stillRejects() {
        byte[] html = SniffFixtures.html();
        stored(html);
        doThrow(SdkClientException.create("timeout")).when(s3).deleteRejectedObject(KEY);

        assertContentMismatch(pendingFor(UploadPurpose.GAME_MEDIA, "image/jpeg", html));
    }

    @Test
    void sniff_readsTheWindowBoundToTheHeadEtag() {
        byte[] png = SniffFixtures.png();
        stored(png);

        verifier.verify(pendingFor(UploadPurpose.GAME_MEDIA, "image/png", png));

        verify(s3).readPrefix(KEY, ETAG, 8192);
    }

    @Test
    void notUploaded_logsOneFullUploadRejectedWarning() {
        when(s3.head(KEY)).thenReturn(Optional.empty());

        List<ILoggingEvent> events =
                logsDuring(() -> verifier.verify(pending(UploadPurpose.GAME_MEDIA, "image/png", 10)));

        assertThat(warnings(events, "upload_rejected"))
                .containsExactly("upload_rejected resourceId=7 purpose=GAME_MEDIA reason=NOT_UPLOADED"
                        + " declared=PNG detected=UNRECOGNIZED");
    }

    @Test
    void contentMismatch_logsOneFullUploadRejectedWarning() {
        byte[] html = SniffFixtures.html();
        stored(html);

        List<ILoggingEvent> events =
                logsDuring(() -> verifier.verify(pendingFor(UploadPurpose.GAME_MEDIA, "image/jpeg", html)));

        assertThat(warnings(events, "upload_rejected"))
                .containsExactly("upload_rejected resourceId=7 purpose=GAME_MEDIA reason=CONTENT_MISMATCH"
                        + " declared=JPEG detected=UNRECOGNIZED");
    }

    @Test
    void disallowedDetectedFormat_logsTheDetectedFormat() {
        byte[] gif = SniffFixtures.gif();
        stored(gif);

        List<ILoggingEvent> events =
                logsDuring(() -> verifier.verify(pendingFor(UploadPurpose.USER_PROFILE_PICTURE, "image/jpeg", gif)));

        assertThat(warnings(events, "upload_rejected"))
                .containsExactly("upload_rejected resourceId=7 purpose=USER_PROFILE_PICTURE"
                        + " reason=CONTENT_MISMATCH declared=JPEG detected=GIF");
    }

    @Test
    void sizeMismatch_logsAnErrorWithSizesAndRejectsWithUnrecognizedDetected() {
        byte[] png = SniffFixtures.png();
        when(s3.head(KEY)).thenReturn(Optional.of(new StoredObject(png.length, ETAG)));

        List<ILoggingEvent> events =
                logsDuring(() -> verifier.verify(pending(UploadPurpose.GAME_MEDIA, "image/png", png.length + 1L)));

        assertThat(events)
                .filteredOn(event -> event.getLevel() == Level.ERROR)
                .extracting(ILoggingEvent::getFormattedMessage)
                .containsExactly(
                        "upload_size_mismatch resourceId=7 declared=" + (png.length + 1L) + " stored=" + png.length);
        assertThat(warnings(events, "upload_rejected"))
                .containsExactly("upload_rejected resourceId=7 purpose=GAME_MEDIA reason=CONTENT_MISMATCH"
                        + " declared=PNG detected=UNRECOGNIZED");
    }

    @Test
    void deleteFailure_alsoLogsOrphanedObject() {
        byte[] html = SniffFixtures.html();
        stored(html);
        doThrow(SdkClientException.create("timeout")).when(s3).deleteRejectedObject(KEY);

        List<ILoggingEvent> events =
                logsDuring(() -> verifier.verify(pendingFor(UploadPurpose.GAME_MEDIA, "image/jpeg", html)));

        assertThat(warnings(events, "orphaned_object")).hasSize(1);
        assertThat(warnings(events, "upload_rejected")).hasSize(1);
    }

    @Test
    void noLoggedMessageContainsTheKeyOrFilename() {
        byte[] html = SniffFixtures.html();
        stored(html);
        ResourceMetadata pending = pendingFor(UploadPurpose.GAME_MEDIA, "image/jpeg", html);
        pending.setFilename("holiday-photo.jpg");
        doThrow(SdkClientException.create("timeout " + KEY)).when(s3).deleteRejectedObject(KEY);

        List<ILoggingEvent> events = logsDuring(() -> verifier.verify(pending));

        assertThat(events).isNotEmpty();
        assertThat(events)
                .extracting(ILoggingEvent::getFormattedMessage)
                .noneMatch(message -> message.contains(KEY) || message.contains("holiday-photo"));
    }

    private List<ILoggingEvent> logsDuring(Runnable action) {
        Logger logger = (Logger) LoggerFactory.getLogger(UploadVerifier.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            assertThatThrownBy(action::run).isInstanceOf(UploadRejectedException.class);
        } finally {
            logger.detachAppender(appender);
        }
        return appender.list;
    }

    private List<String> warnings(List<ILoggingEvent> events, String prefix) {
        return events.stream()
                .filter(event -> event.getLevel() == Level.WARN)
                .map(ILoggingEvent::getFormattedMessage)
                .filter(message -> message.startsWith(prefix))
                .toList();
    }

    private void assertContentMismatch(ResourceMetadata pending) {
        assertThatThrownBy(() -> verifier.verify(pending))
                .isInstanceOfSatisfying(
                        UploadRejectedException.class,
                        e -> assertThat(e.getReason()).isEqualTo(UploadRejectionReason.CONTENT_MISMATCH));
    }
}
