package com.wilton.playground.common.shared;

import java.util.List;

/**
 * What a person reports, as it is while its row is locked.
 *
 * @param responsibleId the account that answers for it, or null if there is none
 * @param file          its picture or video, or null
 */
public record ReportedThing(Long responsibleId, List<ReportedLine> lines, File file) {

    public record File(String key, String mimeType) {}
}
