package com.wilton.playground;

import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.JavaCodeUnitAccess;
import com.wilton.playground.resource.repository.ResourceMetadataRepository;
import com.wilton.playground.resource.service.S3StorageClient;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("conventions")
class StoredFilesConventionsTest {

    private static final String THE_RIGHT_WAY =
            " A file that people have seen may be reported, and then it must stay in"
                    + " storage: remove it with StoredFileRemoval.remove, or from another module with ResourceService or"
                    + " FileRemoval, which ask HeldFiles. Add a method here only if it removes what nobody but its uploader"
                    + " could see";

    @Test
    void onlyTheseDeleteFromStorage() {
        assertThat(callers(call -> call.getTargetOwner().isEquivalentTo(S3StorageClient.class) && deletes(call)))
                .as("These delete files from storage." + THE_RIGHT_WAY)
                .containsExactlyInAnyOrder(
                        "ResourceServiceImpl.deleteBackingFiles",
                        "StoredFileRemovalListener.onStoredFileRemoved",
                        "StoredFileRemovalListener.onUnfinishedUploadRemoved",
                        "UploadVerifier.reject");
    }

    @Test
    void onlyTheseSendAFileToItsRemoval() {
        assertThat(callers(call -> call.getTargetOwner().getSimpleName().equals("StoredFileRemovedEvent")
                        && call.getName().equals("<init>")))
                .as("These have a stored file removed after the commit." + THE_RIGHT_WAY)
                .containsExactlyInAnyOrder("ResourceServiceImpl.promote", "StoredFileRemoval.remove");
    }

    @Test
    void onlyTheseDeleteTheRowOfAFile() {
        assertThat(callers(call ->
                        call.getTargetOwner().isAssignableTo(ResourceMetadataRepository.class) && deletes(call)))
                .as("These delete the row of a file, which leaves the file without an owner." + THE_RIGHT_WAY)
                .containsExactlyInAnyOrder(
                        "ResourceServiceImpl.cleanupStaleResources",
                        "ResourceServiceImpl.forgetRemovedVideoUploads",
                        "StoredFileRemoval.remove");
    }

    private static boolean deletes(JavaCodeUnitAccess<?> call) {
        return call.getName().startsWith("delete");
    }

    private static Set<String> callers(Predicate<JavaCodeUnitAccess<?>> matches) {
        return MainClasses.ALL.stream()
                .flatMap(MainClasses::callsAndReferencesFrom)
                .filter(matches)
                .map(call -> MainClasses.nameOf(call.getOriginOwner()) + "."
                        + call.getOrigin().getName())
                .collect(Collectors.toSet());
    }
}
