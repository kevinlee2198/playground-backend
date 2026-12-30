package com.wilton.playground.notification.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.ReportedThing;
import java.util.Optional;

public interface ReportableMessages {

    /**
     * Share-locks the message until the caller's transaction ends and gives what it says and shows, up to five earlier
     * messages of the chat (oldest first, without their pictures) and the name of a group chat, or of the league or
     * group whose chat it is. Empty, for all of them alike, if the message is gone or deleted, nobody wrote it
     * ("joined"), or the reader is not in the chat. Whether the reader wrote it, and blocks, are not asked: a block
     * hides no message in a chat both are in.
     */
    Optional<ReportedThing> lockForReport(Long messageId, PlaygroundPrincipal reader);
}
