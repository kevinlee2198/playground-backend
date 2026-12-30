package com.wilton.playground.resource.service;

import java.util.Collection;
import java.util.Set;

/**
 * Knows which files stay in storage although their owner deleted them, because somebody reported what they show. Every
 * removal of a confirmed file asks it.
 */
public interface HeldFiles {

    /**
     * Which of these keys to keep. Ask in the transaction that deletes the files' rows, after the deletes reached the
     * database: a report locks what it copies, so by then it is saved or finds nothing to copy.
     */
    Set<String> heldAmong(Collection<String> fileKeys);
}
