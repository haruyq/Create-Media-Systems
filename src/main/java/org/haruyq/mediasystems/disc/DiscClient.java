package org.haruyq.mediasystems.disc;

import org.haruyq.mediasystems.platform.MsThreads;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

import org.haruyq.mediasystems.MediaSystems;
import org.haruyq.mediasystems.client.ClientConfig;
import org.haruyq.mediasystems.client.ClientFiles;
import org.haruyq.mediasystems.p2p.P2pClient;
import org.haruyq.mediasystems.p2p.P2pOverlay;
import org.haruyq.mediasystems.p2p.Transport;
import org.haruyq.mediasystems.playback.ClientStreams;
import org.haruyq.mediasystems.playback.MediaSources;
import org.haruyq.mediasystems.playback.MediaTap;
import org.haruyq.mediasystems.stream.DiscUrl;
import org.haruyq.mediasystems.stream.MediaKind;

import org.jetbrains.annotations.Nullable;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.logging.LogUtils;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;

public final class DiscClient {
    /** The disc this player shares, and its link; null without one. */
    private static volatile DiscSource source;
    private static volatile DiscUrl shared;
    /**
     * The streams of the discs here, by their owner: this player's own, which it shares, and each other player's it
     * plays, all at once. One stream for all, every player sharing a disc lost their own to the next one they saw.
     */
    private static final Map<UUID, DiscStream> STREAMS = new ConcurrentHashMap<>();
    private static Thread reading;
    private static volatile int generation;

    private DiscClient() {
    }

    public static void register(IEventBus modBus) {
        DriveClient.register();
        MediaSources.opens(MediaKind.DISC, DiscClient::open);
        P2pOverlay.add(DiscClient::overlay);
        NeoForge.EVENT_BUS.addListener(DiscClient::commands);
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> {
            clear();
            STREAMS.keySet().forEach(owner -> stream(owner, null));
        });
        P2pClient.changed(DiscClient::changed);
        P2pClient.media(new Transport.Listener() {
            @Override
            public void data(UUID from, byte[] payload) {
                // Each takes its own: its host's, for its disc.
                STREAMS.values().forEach(stream -> stream.data(from, payload));
            }

            @Override
            public void control(UUID from, byte[] payload) {
                STREAMS.values().forEach(stream -> stream.control(from, payload));
            }

            @Override
            public void status(String message) {
            }
        });
    }

    /** {@code owner}'s room has another session, or none (null): its disc's stream went with the one before. */
    private static synchronized void changed(UUID owner, Transport transport) {
        DiscStream next = null;
        if (transport != null && transport.host() && source != null && shared != null) {
            try {
                next = new DiscStream(transport, shared.source(), source, DiscClient::log);
            } catch (IOException failed) {
                say("failed", true, failed.getMessage());
            }
        }
        stream(owner, next);
    }

    /** {@code owner}'s disc is now streamed by {@code next} (null: not at all), in place of what streamed it. */
    private static void stream(UUID owner, DiscStream next) {
        DiscStream before = next == null ? STREAMS.remove(owner) : STREAMS.put(owner, next);
        if (before != null && before != next) {
            before.close();
        }
    }

    /** {@code /cms disc}; the server's {@code /cms config} and {@code /cms p2p} (see P2pClient) share the root. */
    private static void commands(RegisterClientCommandsEvent event) {
        for (String root : List.of(MediaSystems.COMMAND, MediaSystems.LEGACY_COMMAND)) {
            event.getDispatcher().register(Commands.literal(root).then(Commands.literal("disc")
                    .then(Commands.literal("load").then(Commands.argument("path", StringArgumentType.string())
                            .executes(c -> load(StringArgumentType.getString(c, "path"), -1))
                            .then(Commands.argument("title", IntegerArgumentType.integer(0, 99999))
                                    .executes(c -> load(StringArgumentType.getString(c, "path"), IntegerArgumentType.getInteger(c, "title"))))))
                    .then(Commands.literal("unload").executes(c -> {
                        clear();
                        say("unloaded", false);
                        return 1;
                    }))));
        }
    }

    /** What a disc is read for: the disc held for {@code /cms disc load}, or a drive emulator (see DriveClient). */
    public interface Reader {
        /** FFmpeg is downloaded first. */
        void downloading();

        /** It is read, and shared as {@code url} if this says true: false drops it, as it is no longer wanted. */
        boolean loaded(DiscUrl url, DiscSource disc);

        void failed(String message);
    }

    private static int load(String path, int title) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || !(mc.player.getMainHandItem().getItem() instanceof PlaylistItem)) {
            say("hold_disc", true);
            return 0;
        }
        if (busy()) {
            say("busy", true);
            return 0;
        }
        var held = mc.player.getMainHandItem().copy();
        if (load(path, title, new Reader() {
            @Override
            public void downloading() {
                say("downloading", false);
            }

            @Override
            public boolean loaded(DiscUrl url, DiscSource disc) {
                if (!net.minecraft.world.item.ItemStack.matches(held, mc.player.getMainHandItem())) {
                    say("hold_disc", true);
                    return false;
                }
                PacketDistributor.sendToServer(new PlaylistItem.SetPlaylist(List.of(url.toString())));
                say("loaded", false, String.format(java.util.Locale.ROOT, "%.0f", disc.duration()));
                return true;
            }

            @Override
            public void failed(String message) {
                say("failed", true, message);
            }
        }) == 0) {
            return 0;
        }
        say("reading", false);
        return 1;
    }

    /** Whether a disc is still being read: another waits for it (see load). */
    public static boolean busy() {
        return reading != null && reading.isAlive();
    }

    /** Whether load {@code load} is still the disc read or shared: not since unloaded, or another loaded. */
    public static boolean current(int load) {
        return load == generation;
    }

    /**
     * Reads the disc at {@code path} for {@code reader}, in place of the one shared, and hosts a P2P session to share
     * it over. Says which load it is (see current), or 0 if it can't start one now.
     */
    public static int load(String path, int title, Reader reader) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || busy() || !P2pClient.connect(mc.player.getUUID())) {
            return 0;
        }
        clear();
        int request = generation;
        UUID owner = mc.player.getUUID();
        reading = MsThreads.startDaemon("CMS disc reader", () -> {
            try {
                Path disc = Path.of(path).toRealPath();
                DiscSource opened = DiscReaders.open(ClientFiles.DIR.resolve("ffmpeg"), ClientConfig.DISC_FFMPEG_PATH.get(),
                        ClientConfig.DISC_FFPROBE_PATH.get(), disc, title, () -> mc.execute(() -> {
                            if (request == generation) {
                                reader.downloading();
                            }
                        }));
                try {
                    Transport connected = connection(owner);
                    DiscUrl url = new DiscUrl(owner, UUID.randomUUID());
                    DiscStream prepared = new DiscStream(connected, url.source(), opened, DiscClient::log);
                    mc.execute(() -> {
                        if (request != generation || mc.player == null || connected != P2pClient.session(owner)
                                || !reader.loaded(url, opened)) {
                            prepared.close();
                            opened.close();
                            return;
                        }
                        source = opened;
                        shared = url;
                        stream(owner, prepared);
                    });
                } catch (IOException | RuntimeException failed) {
                    opened.close();
                    throw failed;
                }
            } catch (IOException | RuntimeException failed) {
                mc.execute(() -> {
                    if (request == generation) {
                        reader.failed(failed instanceof IOException ? failed.getMessage() : "The disc path is invalid");
                    }
                });
            }
        });
        return request;
    }

    /** The sound and subtitle streams of the disc this player shares, to choose from; null without one. */
    @Nullable
    public static DiscSource.Tracks tracks() {
        DiscSource disc = source;
        return disc == null || shared == null ? null : disc.tracks();
    }

    /**
     * The disc this player shares goes on with sound stream {@code audio} and subtitle stream {@code subtitle} (-1:
     * none) of its title. Under a new link, which this says (null if it can't now): what this computer and its viewers
     * have of the old one was encoded with the streams chosen before, and goes with it.
     */
    @Nullable
    public static synchronized DiscUrl choose(int audio, int subtitle) {
        DiscSource disc = source;
        DiscUrl before = shared;
        Transport session = before == null ? null : P2pClient.session(before.owner());
        if (disc == null || session == null || !session.host()) {
            return null;
        }
        DiscUrl url = new DiscUrl(before.owner(), UUID.randomUUID());
        try {
            DiscStream next = new DiscStream(session, url.source(), disc, DiscClient::log);
            disc.tracks().choose(audio, subtitle);
            shared = url;
            // Before its stream closes under it: this computer's own load of the old link fails then, and says nothing.
            ClientStreams.drop(before.toString());
            stream(url.owner(), next);
            return url;
        } catch (IOException failed) {
            say("failed", true, failed.getMessage());
            return null;
        }
    }

    /**
     * Reads the whole of the disc this player shares as {@code link}, ahead of its playing and as fast as it reads,
     * giving {@code tap} its sound and small pictures with their times in it (see DiscScan). Null if that isn't the
     * disc shared here (another player's comes as its host encodes it, no faster than it plays), or it is a CD, or
     * longer than {@code maxMillis}. Cancelling the result stops the reading.
     */
    @Nullable
    public static CompletableFuture<Void> decodeAhead(String link, long maxMillis, MediaTap tap) {
        DiscSource disc = source;
        DiscUrl url = shared;
        if (disc == null || url == null || !url.equals(DiscUrl.parse(link)) || disc.cd() != null
                || disc.duration() > maxMillis / 1000.0) {
            return null;
        }
        return DiscScan.start(disc, tap);
    }

    /** What the P2P debug overlay shows of the disc streams (see DiscStream#stats); nothing without one. */
    private static List<P2pOverlay.Line> overlay(long now) {
        return STREAMS.values().stream().map(DiscStream::stats)
                .flatMap(stats -> stats.lines(stats.host(), now).stream()).toList();
    }

    /**
     * A shared disc's stream on this computer, from {@code startSeconds} in: joins its host's P2P session (or, as the
     * host, plays the one it shares) and serves its segments here as HLS, which VLC buffers 2 s of.
     */
    private static MediaSources.Opened open(URI link, double startSeconds) throws IOException {
        DiscUrl url = DiscUrl.parse(link.toString());
        if (url == null) {
            throw new IOException("Not a disc's link");
        }
        Transport connected = join(url.owner());
        DiscStream current;
        synchronized (DiscClient.class) {
            // Its room's session went while this waited: left, logged out, or the host's ended.
            if (connected != P2pClient.session(url.owner())) {
                throw new IOException("Disc loading was cancelled");
            }
            current = STREAMS.get(url.owner());
            if (current == null || !current.matches(connected, url.source())) {
                if (connected.host() && !url.equals(shared)) {
                    throw new IOException("Load this disc again with /cms disc load");
                }
                current = new DiscStream(connected, url.source(), connected.host() ? source : null, DiscClient::log);
                stream(url.owner(), current);
            }
        }
        // Opened at the top, VLC buffers on from there until it is told where to play: segments nobody watches,
        // which a DVD's pass seeks away for. Opened where it starts, it asks for the first alone.
        return new MediaSources.Opened(current.prepare(startSeconds), current.duration(), startSeconds <= 0
                ? List.of(":network-caching=2000")
                : List.of(":network-caching=2000", String.format(java.util.Locale.ROOT, ":start-time=%.3f", startSeconds)));
    }

    /**
     * Joins {@code owner}'s P2P session (or, as {@code owner}, hosts one) and waits for its direct connection; off the
     * game thread. Fails with a reason safe to show.
     */
    public static Transport join(UUID owner) throws IOException {
        CompletableFuture<Boolean> joined = new CompletableFuture<>();
        Minecraft.getInstance().execute(() -> joined.complete(P2pClient.connect(owner)));
        try {
            if (!joined.get(10, TimeUnit.SECONDS)) {
                throw new IOException("Could not join the host's P2P session");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("Loading was cancelled");
        } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException failed) {
            throw new IOException("Could not join the host");
        }
        return connection(owner);
    }

    private static Transport connection(UUID owner) throws IOException {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(40);
        while (System.nanoTime() < until) {
            Transport current = P2pClient.session(owner);
            if (current != null && current.hostId().equals(owner) && current.state() != Transport.State.CLOSED
                    && (current.host() || current.connected().contains(owner))) {
                return current;
            }
            if (!P2pClient.active(owner)) {
                throw new IOException("Could not connect directly to the host; check /cms p2p status");
            }
            try {
                Thread.sleep(20);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IOException("Disc connection was cancelled");
            }
        }
        throw new IOException("Could not connect directly to the host; check /cms p2p status");
    }

    /** Stops reading and sharing this player's disc: the others' it plays go on. */
    public static synchronized void clear() {
        generation++;
        if (reading != null) {
            reading.interrupt();
        }
        DiscUrl own = shared;
        shared = null;
        DiscSource loaded = source;
        source = null;
        if (own != null) {
            stream(own.owner(), null);
        }
        if (loaded != null) loaded.close();
    }

    private static void log(String message) {
        LogUtils.getLogger().info("{}", message);
    }

    private static void say(String key, boolean error, Object... args) {
        var player = Minecraft.getInstance().player;
        if (player != null) {
            player.displayClientMessage(Component.translatable("media_systems.disc_stream." + key, args)
                    .withStyle(error ? ChatFormatting.RED : ChatFormatting.GRAY), false);
        }
    }
}
