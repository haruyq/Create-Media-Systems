package org.haruyq.createmediasystems.api.media;

import java.util.concurrent.CompletableFuture;

import org.haruyq.createmediasystems.stream.Streams;
import org.haruyq.createmediasystems.stream.UrlPolicy;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/** The links CMS plays: whether this server allows one, and what CMS's media API knows of it. */
@ApiStatus.Experimental
public final class MediaLinks {
    /** The longest link, in characters. */
    public static final int MAX_LENGTH = UrlPolicy.MAX_LENGTH;

    private MediaLinks() {
    }

    /** What the media API knows of a track: its length (seconds) and title, each null where it doesn't know. */
    public record Info(@Nullable Double seconds, @Nullable String title) {
    }

    /**
     * Whether this server allows {@code url} (its allowedHosts): every link a source plays, a disc holds or a display
     * shows passes this, whoever wrote it. Server, where its settings are.
     */
    public static boolean allowed(@Nullable String url) {
        return url != null && url.length() <= MAX_LENGTH && UrlPolicy.isAllowed(url);
    }

    /**
     * Asks the media API about {@code url}, off the calling thread: failed if it isn't a link, or the API can't play
     * it (with its reason as the message). The future completes on another thread: hand its result to the server
     * thread (MinecraftServer#execute) before touching the level.
     */
    public static CompletableFuture<Info> info(String url) {
        return Streams.info(url).thenApply(info -> new Info(info.duration(), info.title()));
    }
}
