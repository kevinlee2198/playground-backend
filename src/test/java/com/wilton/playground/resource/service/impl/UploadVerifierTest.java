package com.wilton.playground.resource.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.wilton.playground.common.exception.InputNotAcceptedException;
import com.wilton.playground.resource.domain.FileFormat;
import com.wilton.playground.resource.domain.ResourceMetadata;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.service.CleanUpload;
import com.wilton.playground.resource.service.S3StorageClient;
import com.wilton.playground.resource.service.UploadNotArrivedException;
import com.wilton.playground.resource.service.dto.StoredObject;
import java.nio.file.Files;
import java.util.ArrayList;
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
    private static final String INCOMING = "incoming/game/1/abc.jpg";
    private static final String ETAG = "\"e1\"";

    @Mock
    private S3StorageClient s3;

    private UploadVerifier verifier;

    @BeforeEach
    void setUp() {
        verifier = new UploadVerifier(s3, new FormatSniffer());
    }

    private ResourceMetadata pending(UploadPurpose purpose, FileFormat format, long size) {
        ResourceMetadata pending = new ResourceMetadata();
        pending.setId(10L);
        pending.setPurpose(purpose);
        pending.setKey(KEY);
        pending.setFormat(format);
        pending.setSize(size);
        return pending;
    }

    private void stored(byte[] bytes) {
        when(s3.head(INCOMING)).thenReturn(Optional.of(new StoredObject(bytes.length, ETAG)));
        when(s3.readPrefix(INCOMING, ETAG, FormatSniffer.WINDOW_BYTES)).thenReturn(bytes);
    }

    private void storedPhoto(byte[] bytes) {
        stored(bytes);
        doAnswer(invocation -> Files.write(invocation.getArgument(2), bytes))
                .when(s3)
                .download(eq(INCOMING), eq(ETAG), any());
    }

    private ResourceMetadata pendingFor(UploadPurpose purpose, FileFormat format, byte[] bytes) {
        return pending(purpose, format, bytes.length);
    }

    @Test
    void missingObject_isNotUploaded_deletesNothing() {
        when(s3.head(INCOMING)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> verifier.clean(pending(UploadPurpose.GAME_MEDIA, FileFormat.PNG, 10)))
                .isInstanceOf(UploadNotArrivedException.class);

        verify(s3, never()).deleteRejectedObject(any());
        verify(s3, never()).readPrefix(anyString(), anyString(), anyInt());
    }

    @Test
    void aPhoto_isStoredClean_withTheSizeOfTheCleanFile() {
        byte[] png = PhotoFixtures.ofSize(FileFormat.PNG, 1024);
        byte[] clean = PhotoFixtures.plain(FileFormat.PNG);
        storedPhoto(png);
        List<byte[]> storedFiles = new ArrayList<>();
        doAnswer(invocation -> storedFiles.add(Files.readAllBytes(invocation.getArgument(2))))
                .when(s3)
                .store(eq(KEY), eq("image/png"), any());

        CleanUpload result = verifier.clean(pendingFor(UploadPurpose.GAME_MEDIA, FileFormat.PNG, png));

        assertThat(result).isEqualTo(new CleanUpload(10L, FileFormat.PNG, clean.length));
        assertThat(storedFiles).containsExactly(clean);
        verify(s3, never()).copy(any(), any(), any());
    }

    @Test
    void aPhotoOrVideoThatIsStoredAlready_isNotTransferredAgain() {
        when(s3.head(KEY)).thenReturn(Optional.of(new StoredObject(700, "\"e2\"")));

        stored(PhotoFixtures.ofSize(FileFormat.PNG, 1024));
        assertThat(verifier.clean(pending(UploadPurpose.GAME_MEDIA, FileFormat.PNG, 1024)))
                .isEqualTo(new CleanUpload(10L, FileFormat.PNG, 700));

        byte[] video = SniffFixtures.ftyp("isom", "isom");
        stored(video);
        assertThat(verifier.clean(pendingFor(UploadPurpose.GAME_MEDIA, FileFormat.MP4, video)))
                .isEqualTo(new CleanUpload(10L, FileFormat.MP4, 700));

        verify(s3, never()).download(any(), any(), any());
        verify(s3, never()).store(any(), any(), any());
        verify(s3, never()).copy(any(), any(), any());
    }

    @Test
    void aPhotoThatCannotBeCleaned_isNotStored_andIsDeleted() {
        byte[] png = SniffFixtures.png();
        storedPhoto(png);

        List<ILoggingEvent> events =
                logsDuring(() -> verifier.clean(pendingFor(UploadPurpose.GAME_MEDIA, FileFormat.PNG, png)));

        assertThat(warnings(events, "upload_rejected"))
                .containsExactly(
                        "upload_rejected purpose=GAME_MEDIA reason=CANNOT_BE_CLEANED declared=PNG detected=PNG");
        verify(s3).deleteRejectedObject(INCOMING);
        verify(s3, never()).store(any(), any(), any());
    }

    @Test
    void pngDeclaredJpeg_isAcceptedAsPng() {
        byte[] png = PhotoFixtures.plain(FileFormat.PNG);
        storedPhoto(png);

        CleanUpload result = verifier.clean(pendingFor(UploadPurpose.USER_PROFILE_PICTURE, FileFormat.JPEG, png));

        assertThat(result.format()).isEqualTo(FileFormat.PNG);
        verify(s3, never()).deleteRejectedObject(any());
    }

    @Test
    void apngDeclaredPng_onProfilePicture_isAcceptedAsPng() {
        byte[] apng = PhotoFixtures.animatedPng();
        storedPhoto(apng);

        CleanUpload result = verifier.clean(pendingFor(UploadPurpose.USER_PROFILE_PICTURE, FileFormat.PNG, apng));

        assertThat(result.format()).isEqualTo(FileFormat.PNG);
    }

    @Test
    void quicktimeDeclaredMp4_onGameMedia_isAcceptedAsQuicktime() {
        byte[] mov = SniffFixtures.ftyp("qt  ", "qt  ");
        stored(mov);

        CleanUpload result = verifier.clean(pendingFor(UploadPurpose.GAME_MEDIA, FileFormat.MP4, mov));

        assertThat(result).isEqualTo(new CleanUpload(10L, FileFormat.QUICKTIME, mov.length));
        verify(s3).copy(INCOMING, ETAG, KEY);
        verify(s3, never()).download(any(), any(), any());
    }

    @Test
    void htmlDeclaredJpeg_isContentMismatch_deletesTheObject() {
        byte[] html = SniffFixtures.html();
        stored(html);

        assertContentMismatch(pendingFor(UploadPurpose.GAME_MEDIA, FileFormat.JPEG, html));

        verify(s3).deleteRejectedObject(INCOMING);
    }

    @Test
    void heicDeclaredJpeg_onProfilePicture_isContentMismatch() {
        byte[] heic = SniffFixtures.heic();
        stored(heic);

        assertContentMismatch(pendingFor(UploadPurpose.USER_PROFILE_PICTURE, FileFormat.JPEG, heic));

        verify(s3).deleteRejectedObject(INCOMING);
    }

    @Test
    void gifBytes_onProfilePicture_isContentMismatch() {
        byte[] gif = SniffFixtures.gif();
        stored(gif);

        assertContentMismatch(pendingFor(UploadPurpose.USER_PROFILE_PICTURE, FileFormat.JPEG, gif));

        verify(s3).deleteRejectedObject(INCOMING);
    }

    @Test
    void videoBytesDeclaredImage_onGameMedia_isContentMismatch() {
        byte[] mp4 = SniffFixtures.ftyp("isom", "isom");
        stored(mp4);

        assertContentMismatch(pendingFor(UploadPurpose.GAME_MEDIA, FileFormat.PNG, mp4));

        verify(s3).deleteRejectedObject(INCOMING);
    }

    @Test
    void sizeDiffersFromDeclared_isContentMismatch_deletesTheObject() {
        byte[] png = SniffFixtures.png();
        when(s3.head(INCOMING)).thenReturn(Optional.of(new StoredObject(png.length, ETAG)));

        assertContentMismatch(pending(UploadPurpose.GAME_MEDIA, FileFormat.PNG, png.length + 1L));

        verify(s3).deleteRejectedObject(INCOMING);
        verify(s3, never()).readPrefix(anyString(), anyString(), anyInt());
    }

    @Test
    void deleteFailure_stillRejects() {
        byte[] html = SniffFixtures.html();
        stored(html);
        doThrow(SdkClientException.create("timeout")).when(s3).deleteRejectedObject(INCOMING);

        assertContentMismatch(pendingFor(UploadPurpose.GAME_MEDIA, FileFormat.JPEG, html));
    }

    @Test
    void sniff_readsTheWindowBoundToTheHeadEtag() {
        byte[] png = PhotoFixtures.plain(FileFormat.PNG);
        storedPhoto(png);

        verifier.clean(pendingFor(UploadPurpose.GAME_MEDIA, FileFormat.PNG, png));

        verify(s3).readPrefix(INCOMING, ETAG, 8192);
    }

    @Test
    void notUploaded_leavesTheLoggingToTheThrownException() {
        when(s3.head(INCOMING)).thenReturn(Optional.empty());

        assertThat(logsDuring(() -> verifier.clean(pending(UploadPurpose.GAME_MEDIA, FileFormat.PNG, 10))))
                .isEmpty();
    }

    @Test
    void contentMismatch_logsOneFullUploadRejectedWarning() {
        byte[] html = SniffFixtures.html();
        stored(html);

        List<ILoggingEvent> events =
                logsDuring(() -> verifier.clean(pendingFor(UploadPurpose.GAME_MEDIA, FileFormat.JPEG, html)));

        assertThat(warnings(events, "upload_rejected"))
                .containsExactly("upload_rejected purpose=GAME_MEDIA reason=CONTENT_MISMATCH"
                        + " declared=JPEG detected=UNRECOGNIZED");
    }

    @Test
    void disallowedDetectedFormat_logsTheDetectedFormat() {
        byte[] gif = SniffFixtures.gif();
        stored(gif);

        List<ILoggingEvent> events =
                logsDuring(() -> verifier.clean(pendingFor(UploadPurpose.USER_PROFILE_PICTURE, FileFormat.JPEG, gif)));

        assertThat(warnings(events, "upload_rejected"))
                .containsExactly("upload_rejected purpose=USER_PROFILE_PICTURE"
                        + " reason=CONTENT_MISMATCH declared=JPEG detected=GIF");
    }

    @Test
    void sizeMismatch_logsAnErrorWithSizesAndRejectsWithUnrecognizedDetected() {
        byte[] png = SniffFixtures.png();
        when(s3.head(INCOMING)).thenReturn(Optional.of(new StoredObject(png.length, ETAG)));

        List<ILoggingEvent> events =
                logsDuring(() -> verifier.clean(pending(UploadPurpose.GAME_MEDIA, FileFormat.PNG, png.length + 1L)));

        assertThat(events)
                .filteredOn(event -> event.getLevel() == Level.ERROR)
                .extracting(ILoggingEvent::getFormattedMessage)
                .containsExactly("upload_size_mismatch declared=" + (png.length + 1L) + " stored=" + png.length);
        assertThat(warnings(events, "upload_rejected"))
                .containsExactly("upload_rejected purpose=GAME_MEDIA reason=CONTENT_MISMATCH"
                        + " declared=PNG detected=UNRECOGNIZED");
    }

    @Test
    void deleteFailure_alsoLogsOrphanedObject() {
        byte[] html = SniffFixtures.html();
        stored(html);
        doThrow(SdkClientException.create("timeout")).when(s3).deleteRejectedObject(INCOMING);

        List<ILoggingEvent> events =
                logsDuring(() -> verifier.clean(pendingFor(UploadPurpose.GAME_MEDIA, FileFormat.JPEG, html)));

        assertThat(warnings(events, "orphaned_object")).containsExactly("orphaned_object reason=SdkClientException");
        assertThat(warnings(events, "upload_rejected")).hasSize(1);
    }

    @Test
    void noLoggedMessageContainsTheKey() {
        byte[] html = SniffFixtures.html();
        stored(html);
        ResourceMetadata pending = pendingFor(UploadPurpose.GAME_MEDIA, FileFormat.JPEG, html);
        doThrow(SdkClientException.create("timeout " + KEY)).when(s3).deleteRejectedObject(INCOMING);

        List<ILoggingEvent> events = logsDuring(() -> verifier.clean(pending));

        assertThat(events).isNotEmpty();
        assertThat(events).extracting(ILoggingEvent::getFormattedMessage).noneMatch(message -> message.contains(KEY));
    }

    private List<ILoggingEvent> logsDuring(Runnable action) {
        Logger logger = (Logger) LoggerFactory.getLogger(UploadVerifier.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            assertThatThrownBy(action::run)
                    .isInstanceOfAny(InputNotAcceptedException.class, UploadNotArrivedException.class);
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
        assertThatThrownBy(() -> verifier.clean(pending)).isInstanceOf(InputNotAcceptedException.class);
    }
}
