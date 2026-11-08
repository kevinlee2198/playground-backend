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

import com.wilton.playground.resource.domain.FileFormat;
import com.wilton.playground.resource.domain.ResourceMetadata;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.domain.UploadRejectionReason;
import com.wilton.playground.resource.service.S3StorageClient;
import com.wilton.playground.resource.service.UploadRejectedException;
import com.wilton.playground.resource.service.dto.StoredObject;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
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
    void pngDeclaredPng_isAccepted_withTheHeadSize() {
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

    private void assertContentMismatch(ResourceMetadata pending) {
        assertThatThrownBy(() -> verifier.verify(pending))
                .isInstanceOfSatisfying(
                        UploadRejectedException.class,
                        e -> assertThat(e.getReason()).isEqualTo(UploadRejectionReason.CONTENT_MISMATCH));
    }
}
