package org.haruyq.createmediasystems.api.media;

import java.util.concurrent.CompletableFuture;

import org.haruyq.createmediasystems.stream.Streams;
import org.haruyq.createmediasystems.stream.UrlPolicy;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/** The links CMS plays: whether this server allows one, and what its title/duration cache knows of it. */
@ApiStatus.Experimental
public final class MediaLinks {
    /** The longest link, in characters. */
    public static final int MAX_LENGTH = UrlPolicy.MAX_LENGTH;

    private MediaLinks() {
    }

    /** What the server's SQLite cache knows of a track: its length (seconds) and title, each null where unknown. */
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
     * Looks up cached metadata for {@code url} in the server's SQLite title/duration cache: fails if it isn't a valid
     * link.
     */
    public static CompletableFuture<Info> info(String url) {
        return Streams.info(url).thenApply(info -> new Info(info.duration(), info.title()));
    }
}
