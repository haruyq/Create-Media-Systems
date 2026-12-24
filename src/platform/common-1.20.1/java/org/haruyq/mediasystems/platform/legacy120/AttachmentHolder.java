package org.haruyq.mediasystems.platform.legacy120;

import java.util.Map;

/** Duck interface mixed into BlockEntity and LevelChunk on MC 1.20.1 for persistent/transient attachments. */
public interface AttachmentHolder {
    Map<String, Object> mediaSystems$attachments();
}
