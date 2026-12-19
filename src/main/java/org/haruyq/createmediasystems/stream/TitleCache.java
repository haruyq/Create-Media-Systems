package org.haruyq.createmediasystems.stream;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import org.haruyq.createmediasystems.CreateMediaSystems;
import org.jetbrains.annotations.Nullable;
import org.sqlite.JDBC;

import com.mojang.logging.LogUtils;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Server-side SQLite cache of custom disc and video titles (and known track durations), stored in
 * {@code <world>/data/create_media_systems_titles.db} and served to clients on demand over NeoForge packets.
 * <p>
 * When a client needs a title (e.g. disc tooltip, playlist screen, remote) it asks the server via {@link Query}.
 * Cache hits return immediately with {@link Response} ({@code found=true}); misses tell the client to resolve locally
 * and share the result via {@link Report}, persisting it in SQLite for every player on the server.
 */
public final class TitleCache {
    public static final int MAX_TITLE_LENGTH = 512;
    static final int MAX_ENTRIES = 50_000;
    private static final int MEMORY_CAP = 2048;
    private static final int MAX_WAITERS = 512;
    private static final long REPORT_WINDOW_NANOS = TimeUnit.SECONDS.toNanos(10);
    private static final int MAX_REPORTS_PER_WINDOW = 128;

    public record Entry(String title, @Nullable Double duration) {
    }

    @FunctionalInterface
    public interface StoredListener {
        void stored(ServerPlayer reporter, String url, String title);
    }

    private static final Object LOCK = new Object();
    @Nullable
    private static Store store;
    /** Small LRU read-through cache in front of SQLite so tick-rate duration checks avoid disk/JDBC work. */
    private static final Map<String, Optional<Entry>> MEMORY = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Optional<Entry>> eldest) {
            return size() > MEMORY_CAP;
        }
    };
    /** Players currently awaiting a title for a given canonical URL key; notified as soon as any client reports it. */
    private static final Map<String, Set<UUID>> WAITERS = new LinkedHashMap<>();
    private static final Map<UUID, long[]> REPORT_RATES = new HashMap<>();
    private static final List<StoredListener> LISTENERS = new CopyOnWriteArrayList<>();

    /** Client-side handler for {@link Response}; wired in ClientStreams. */
    private static volatile Consumer<Response> client = response -> { };

    private TitleCache() {
    }

    public static void client(Consumer<Response> handler) {
        client = handler;
    }

    public static void onStored(StoredListener listener) {
        LISTENERS.add(listener);
    }

    public static Path dbPath(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("data").resolve(CreateMediaSystems.MOD_ID + "_titles.db");
    }

    public static void serverStarting(MinecraftServer server) {
        open(dbPath(server));
    }

    public static void open(Path path) {
        synchronized (LOCK) {
            closeLocked();
            try {
                store = new Store(path, MAX_ENTRIES);
            } catch (IOException | SQLException | LinkageError error) {
                LogUtils.getLogger().error("Could not open CMS SQLite title cache at {}; falling back to memory only",
                        path, error);
                store = null;
            }
        }
    }

    public static void serverStopped() {
        synchronized (LOCK) {
            closeLocked();
        }
    }

    public static void playerLoggedOut(UUID playerId) {
        synchronized (LOCK) {
            REPORT_RATES.remove(playerId);
            WAITERS.values().removeIf(set -> {
                set.remove(playerId);
                return set.isEmpty();
            });
        }
    }

    private static void closeLocked() {
        MEMORY.clear();
        WAITERS.clear();
        REPORT_RATES.clear();
        if (store != null) {
            store.close();
            store = null;
        }
    }

    /** Looks up {@code url} in the server's cache (memory + SQLite). */
    public static Optional<Entry> get(String url) {
        String key = key(url);
        if (key.isEmpty()) {
            return Optional.empty();
        }
        synchronized (LOCK) {
            Optional<Entry> cached = MEMORY.get(key);
            if (cached != null) {
                return cached;
            }
            Optional<Entry> found = store != null ? store.get(key) : Optional.empty();
            MEMORY.put(key, found);
            return found;
        }
    }

    /** Persists {@code title} (and optional positive finite {@code duration}) for {@code url} in SQLite. */
    public static void put(String url, String title, @Nullable Double duration) {
        String key = key(url);
        String clean = sanitizeTitle(title);
        if (key.isEmpty() || clean.isEmpty()) {
            return;
        }
        Double validDuration = duration != null && MediaItem.plausibleLength(duration) ? duration : null;
        synchronized (LOCK) {
            Optional<Entry> prev = MEMORY.get(key);
            Double mergedDuration = validDuration != null ? validDuration
                    : prev != null && prev.isPresent() ? prev.get().duration() : null;
            Entry entry = new Entry(clean, mergedDuration);
            MEMORY.put(key, Optional.of(entry));
            if (store != null) {
                store.put(key, clean, validDuration);
            }
        }
    }

    /** Updates the cached duration of an already-cached title row (called when a listener's VLC reports length). */
    static void putDuration(String url, double duration) {
        if (!MediaItem.plausibleLength(duration)) {
            return;
        }
        String key = key(url);
        if (key.isEmpty()) {
            return;
        }
        synchronized (LOCK) {
            Optional<Entry> cached = MEMORY.get(key);
            if (cached != null && cached.isPresent() && cached.get().duration() == null) {
                MEMORY.put(key, Optional.of(new Entry(cached.get().title(), duration)));
            }
            if (store != null) {
                store.putDuration(key, duration);
            }
        }
    }

    /** Canonical cache key for {@code url}: trimmed, with localized provider URLs normalized. */
    public static String key(String url) {
        if (url == null) {
            return "";
        }
        String trimmed = url.strip();
        if (trimmed.isEmpty() || trimmed.length() > UrlPolicy.MAX_LENGTH) {
            return "";
        }
        try {
            return ProviderUrls.canonical(URI.create(trimmed)).toString();
        } catch (IllegalArgumentException invalid) {
            return trimmed;
        }
    }

    public static String sanitizeTitle(@Nullable String title) {
        if (title == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(Math.min(title.length(), MAX_TITLE_LENGTH));
        boolean lastSpace = false;
        for (int i = 0; i < title.length() && sb.length() < MAX_TITLE_LENGTH; i++) {
            char c = title.charAt(i);
            if (c < 0x20 || c == 0x7f) {
                if (!lastSpace && !sb.isEmpty()) {
                    sb.append(' ');
                    lastSpace = true;
                }
            } else {
                sb.append(c);
                lastSpace = false;
            }
        }
        return sb.toString().strip();
    }

    /** Handles a client's on-demand query for {@code url}'s cached title. */
    private static void queried(ServerPlayer player, String rawUrl) {
        String url = rawUrl.strip();
        if (MediaKind.of(url) != MediaKind.WEB || !UrlPolicy.isAllowed(url)) {
            PacketDistributor.sendToPlayer(player, new Response(url, "", false, false));
            return;
        }
        Optional<Entry> found = get(url);
        if (found.isPresent()) {
            PacketDistributor.sendToPlayer(player, new Response(url, found.get().title(), true, true));
            return;
        }
        String key = key(url);
        synchronized (LOCK) {
            if (!key.isEmpty()) {
                if (!WAITERS.containsKey(key) && WAITERS.size() >= MAX_WAITERS) {
                    var oldest = WAITERS.keySet().iterator();
                    if (oldest.hasNext()) {
                        oldest.next();
                        oldest.remove();
                    }
                }
                WAITERS.computeIfAbsent(key, k -> new HashSet<>()).add(player.getUUID());
            }
        }
        PacketDistributor.sendToPlayer(player, new Response(url, "", false, true));
    }

    /** Handles a client reporting a title (and optional duration) it resolved locally. */
    private static void reported(ServerPlayer player, Report report) {
        String url = report.url().strip();
        if (MediaKind.of(url) != MediaKind.WEB || !UrlPolicy.isAllowed(url)) {
            return;
        }
        String clean = sanitizeTitle(report.title());
        if (clean.isEmpty()) {
            return;
        }
        if (!allowReport(player.getUUID())) {
            return;
        }
        Double duration = MediaItem.plausibleLength(report.duration()) ? (double) report.duration() : null;
        put(url, clean, duration);
        if (duration != null) {
            Streams.cacheDuration(url, duration);
        }
        for (StoredListener listener : LISTENERS) {
            listener.stored(player, url, clean);
        }
        String key = key(url);
        Set<UUID> notify;
        synchronized (LOCK) {
            Set<UUID> waiting = WAITERS.remove(key);
            notify = waiting == null ? Collections.emptySet() : Set.copyOf(waiting);
        }
        if (!notify.isEmpty()) {
            Response response = new Response(url, clean, true, true);
            for (UUID playerId : notify) {
                ServerPlayer target = player.server.getPlayerList().getPlayer(playerId);
                if (target != null && !target.hasDisconnected()) {
                    PacketDistributor.sendToPlayer(target, response);
                }
            }
        }
    }

    private static boolean allowReport(UUID playerId) {
        long now = System.nanoTime();
        synchronized (LOCK) {
            long[] bucket = REPORT_RATES.computeIfAbsent(playerId, k -> new long[] {now, 0});
            if (now - bucket[0] > REPORT_WINDOW_NANOS) {
                bucket[0] = now;
                bucket[1] = 0;
            }
            return ++bucket[1] <= MAX_REPORTS_PER_WINDOW;
        }
    }

    static void registerPayloads(PayloadRegistrar registrar) {
        registrar.playToServer(Query.TYPE, Query.CODEC,
                (payload, context) -> queried((ServerPlayer) context.player(), payload.url()));
        registrar.playToServer(Report.TYPE, Report.CODEC,
                (payload, context) -> reported((ServerPlayer) context.player(), payload));
        registrar.playToClient(Response.TYPE, Response.CODEC,
                (payload, context) -> client.accept(payload));
    }

    /** Client → server: ask whether the server SQLite DB already has a cached title for {@code url}. */
    public record Query(String url) implements CustomPacketPayload {
        public static final Type<Query> TYPE = new Type<>(CreateMediaSystems.id("title_query"));
        public static final StreamCodec<ByteBuf, Query> CODEC = StreamPackets.URL.map(Query::new, Query::url);

        @Override
        public Type<Query> type() {
            return TYPE;
        }
    }

    /** Server → client: cached title for {@code url}, or a miss telling an allowed client to resolve locally. */
    public record Response(String url, String title, boolean found, boolean allowed) implements CustomPacketPayload {
        public static final Type<Response> TYPE = new Type<>(CreateMediaSystems.id("title_response"));
        public static final StreamCodec<ByteBuf, Response> CODEC = StreamCodec.composite(
                StreamPackets.URL, Response::url,
                ByteBufCodecs.stringUtf8(MAX_TITLE_LENGTH), Response::title,
                ByteBufCodecs.BOOL, Response::found,
                ByteBufCodecs.BOOL, Response::allowed,
                Response::new);

        @Override
        public Type<Response> type() {
            return TYPE;
        }
    }

    /** Client → server: report a title (and optional duration in seconds, 0 if unknown) resolved locally. */
    public record Report(String url, String title, float duration) implements CustomPacketPayload {
        public static final Type<Report> TYPE = new Type<>(CreateMediaSystems.id("title_report"));
        public static final StreamCodec<ByteBuf, Report> CODEC = StreamCodec.composite(
                StreamPackets.URL, Report::url,
                ByteBufCodecs.stringUtf8(MAX_TITLE_LENGTH), Report::title,
                ByteBufCodecs.FLOAT, Report::duration,
                Report::new);

        @Override
        public Type<Report> type() {
            return TYPE;
        }
    }

    /** Direct SQLite-backed store (instantiated directly via {@link JDBC} to stay independent of DriverManager). */
    public static final class Store implements AutoCloseable {
        private static final int PRUNE_EVERY = 100;
        private final Connection connection;
        private final int maxEntries;
        private int writes;

        public Store(Path file, int maxEntries) throws IOException, SQLException {
            this.maxEntries = Math.max(1, maxEntries);
            Path parent = file.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Properties props = new Properties();
            props.setProperty("journal_mode", "WAL");
            props.setProperty("synchronous", "NORMAL");
            props.setProperty("busy_timeout", "5000");
            Connection opened = new JDBC().connect("jdbc:sqlite:" + file.toAbsolutePath(), props);
            if (opened == null) {
                throw new SQLException("SQLite JDBC driver returned null connection");
            }
            this.connection = opened;
            try (Statement st = connection.createStatement()) {
                st.execute("""
                        CREATE TABLE IF NOT EXISTS titles (
                            url TEXT PRIMARY KEY,
                            title TEXT NOT NULL,
                            duration REAL,
                            updated_at INTEGER NOT NULL
                        )
                        """);
                st.execute("CREATE INDEX IF NOT EXISTS idx_titles_updated_at ON titles (updated_at)");
            } catch (SQLException error) {
                close();
                throw error;
            }
        }

        public synchronized Optional<Entry> get(String urlKey) {
            try (PreparedStatement ps = connection.prepareStatement(
                    "SELECT title, duration FROM titles WHERE url = ?")) {
                ps.setString(1, urlKey);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return Optional.empty();
                    }
                    String title = rs.getString(1);
                    double rawDuration = rs.getDouble(2);
                    Double duration = rs.wasNull() || !Double.isFinite(rawDuration) || rawDuration <= 0
                            ? null : rawDuration;
                    return Optional.of(new Entry(title, duration));
                }
            } catch (SQLException error) {
                LogUtils.getLogger().warn("SQLite title lookup failed: {}", error.getMessage());
                return Optional.empty();
            }
        }

        public synchronized void put(String urlKey, String title, @Nullable Double duration) {
            long now = System.currentTimeMillis();
            try (PreparedStatement ps = connection.prepareStatement("""
                    INSERT INTO titles (url, title, duration, updated_at)
                    VALUES (?, ?, ?, ?)
                    ON CONFLICT(url) DO UPDATE SET
                        title = excluded.title,
                        duration = COALESCE(excluded.duration, titles.duration),
                        updated_at = excluded.updated_at
                    """)) {
                ps.setString(1, urlKey);
                ps.setString(2, title);
                if (duration != null && Double.isFinite(duration) && duration > 0) {
                    ps.setDouble(3, duration);
                } else {
                    ps.setNull(3, Types.REAL);
                }
                ps.setLong(4, now);
                ps.executeUpdate();
                if (++writes % PRUNE_EVERY == 0) {
                    prune();
                }
            } catch (SQLException error) {
                LogUtils.getLogger().warn("SQLite title write failed: {}", error.getMessage());
            }
        }

        public synchronized void putDuration(String urlKey, double duration) {
            if (!Double.isFinite(duration) || duration <= 0) {
                return;
            }
            try (PreparedStatement ps = connection.prepareStatement("""
                    UPDATE titles SET duration = ?, updated_at = ?
                    WHERE url = ? AND (duration IS NULL OR duration <= 0)
                    """)) {
                ps.setDouble(1, duration);
                ps.setLong(2, System.currentTimeMillis());
                ps.setString(3, urlKey);
                ps.executeUpdate();
            } catch (SQLException error) {
                LogUtils.getLogger().warn("SQLite duration update failed: {}", error.getMessage());
            }
        }

        synchronized void prune() throws SQLException {
            int count = size();
            int excess = count - maxEntries;
            if (excess <= 0) {
                return;
            }
            try (PreparedStatement ps = connection.prepareStatement("""
                    DELETE FROM titles WHERE url IN (
                        SELECT url FROM titles ORDER BY updated_at ASC LIMIT ?
                    )
                    """)) {
                ps.setInt(1, excess);
                ps.executeUpdate();
            }
        }

        public synchronized int size() {
            try (Statement st = connection.createStatement();
                 ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM titles")) {
                return rs.next() ? rs.getInt(1) : 0;
            } catch (SQLException error) {
                return 0;
            }
        }

        @Override
        public synchronized void close() {
            try {
                connection.close();
            } catch (SQLException ignored) {
            }
        }
    }
}
