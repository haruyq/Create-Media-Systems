package org.haruyq.mediasystems.playback;

import org.haruyq.mediasystems.platform.MsThreads;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.net.URI;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import javax.sound.sampled.AudioFormat;

import org.haruyq.mediasystems.stream.Streams;

import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundSource;
import org.junit.jupiter.api.Test;

import net.minecraft.client.sounds.AudioStream;

class NativeAudioTest {
    private static final BlockPos JUKEBOX = new BlockPos(3, 64, 3);

    private static final URI SOURCE = URI.create("https://media.invalid/synthetic.mkv");
    private static final NativeAudio.Status VOD = new NativeAudio.Status(true, false, true, false, false);
    private static final StreamSpec.Emitter HEARD = new StreamSpec.Emitter(null, null, () -> true, () -> true, () -> 1, null);

    /** What a stream of {@code source} from {@code start} s plays: of {@code playback}'s {@code load} if not null. */
    private static StreamSpec spec(URI source, BlockPos playback, long load, double start, Streams.Channel channel) {
        StreamSpec spec = new StreamSpec(source.toString(), start, channel, SoundSource.RECORDS, HEARD, s -> {});
        return playback == null ? spec : spec.from(playback, load, null);
    }

    /** The same, of the moving disc {@code disc}. */
    private static StreamSpec spec(URI source, BlockPos playback, long load, double start, Streams.Channel channel,
                                   StreamSpec.DiscClock disc) {
        return spec(source, playback, load, start, channel).movingDisc(disc.id(), disc.seconds());
    }

    static final class Tap implements CmsStream {
        final AtomicInteger closes = new AtomicInteger();

        @Override public AudioFormat getFormat() { return new AudioFormat(48_000, 16, 1, true, false); }
        @Override public ByteBuffer read(int size) { return ByteBuffer.allocateDirect(96); }
        @Override public void close() { closes.incrementAndGet(); }
        @Override public long attach(int source, long now) { return source + now; }
    }

    static final class Player implements NativeAudio.Backend {
        final Tap tap = new Tap();
        AudioStream tapped = tap;
        final AtomicInteger releases = new AtomicInteger();
        final List<String> actions = java.util.Collections.synchronizedList(new ArrayList<>());
        volatile NativeAudio.Status state = VOD;
        long sought = -1;
        Streams.Channel channel;
        boolean failStart;
        boolean failTap;
        /** Where it was asked to open (ms), from its playback's own clock; -1 for the top. */
        long opened = -1;
        volatile long positionMillis = -1;

        @Override public AudioStream tap(Streams.Channel channel) throws IOException {
            actions.add("tap"); this.channel = channel;
            if (failTap) throw new IOException("no tap");
            return tapped;
        }
        @Override public void start(URI uri, java.util.function.DoubleSupplier opensAt) {
            actions.add("start");
            if (opensAt != null) opened = Math.round(opensAt.getAsDouble() * 1000);
            if (failStart) throw new IllegalArgumentException("secret signed URL");
        }
        @Override public NativeAudio.Status status() { return state; }
        @Override public void seek(long millis) { actions.add("seek"); sought = millis; }
        /** Done once its playback may play: resumed before that, it played ahead of its other listeners. */
        volatile java.util.concurrent.Future<?> until;
        volatile boolean early;

        @Override public void resume() {
            actions.add("resume");
            early |= until != null && !until.isDone();
        }
        @Override public long time() { return positionMillis; }
        @Override public void release() { releases.incrementAndGet(); }
    }

    @Test
    void joinsVodAfterResolutionAndPreservesSpeakerChannel() throws Exception {
        Player player = new Player();
        try (AudioStream stream = own(player, 5, System.nanoTime() - 2_000_000_000L,
                () -> false, Streams.Channel.RIGHT)) {
            assertTrue(player.sought >= 7000 && player.sought < 7300);
            assertEquals(List.of("tap", "start", "seek", "resume"), player.actions);
            assertEquals(Streams.Channel.RIGHT, player.channel);
            assertEquals(48_000, stream.getFormat().getSampleRate());
        }
        assertEquals(1, player.releases.get());
    }

    @Test
    void rapidShotsOfTheSameSongHaveIndependentPlayersAndServerPositions() throws Exception {
        Player first = new Player();
        Player second = new Player();
        long asked = System.nanoTime();
        var a = new StreamSpec.DiscClock(java.util.UUID.randomUUID(), () -> 27.5);
        var b = new StreamSpec.DiscClock(java.util.UUID.randomUUID(), () -> 1.25);
        try (AudioStream one = NativeAudio.open(() -> first, spec(SOURCE, null, 0, 0, Streams.Channel.MIX, a), asked, () -> false, null)) {
            try (AudioStream two = NativeAudio.open(() -> second, spec(SOURCE, null, 0, 0, Streams.Channel.MIX, b), asked, () -> false, null)) {
                assertEquals(27500, first.opened, "CD A follows its own server position");
                assertEquals(1250, second.opened, "CD B must not tap A even when fired in the same tick");
                assertEquals(1, first.actions.stream().filter("start"::equals).count());
                assertEquals(1, second.actions.stream().filter("start"::equals).count());
            }
            assertEquals(0, first.releases.get(), "removing CD B does not stop CD A");
            assertEquals(1, second.releases.get());
        }
        assertEquals(1, first.releases.get());
    }

    @Test
    void rejoiningOneDiscUsesThatDiscsPlayerRatherThanTheOtherShots() throws Exception {
        Player player = new Player();
        long asked = System.nanoTime();
        var disc = new StreamSpec.DiscClock(java.util.UUID.randomUUID(), () -> 8.0);
        try (AudioStream one = NativeAudio.open(() -> player, spec(SOURCE, null, 0, 8, Streams.Channel.MIX, disc), asked, () -> false, null);
             AudioStream rejoined = NativeAudio.open(() -> fail("same CD must share its own decoder"),
                     spec(SOURCE, null, 0, 8, Streams.Channel.MIX, disc), asked + 20_000_000_000L, () -> false, null)) {
            assertEquals(8000, player.opened);
            assertEquals(1, player.actions.stream().filter("start"::equals).count());
        }
        assertEquals(1, player.releases.get());
    }

    @Test
    void anInputOpenedAtTheServerPositionIsNotSoughtAgainWhilePaused() throws Exception {
        Player player = new Player();
        var disc = new StreamSpec.DiscClock(java.util.UUID.randomUUID(), () -> 45.0);
        try (AudioStream ignored = NativeAudio.open(() -> player, spec(SOURCE, null, 0, 45, Streams.Channel.MIX, disc), System.nanoTime(), () -> false, null)) {
            assertEquals(List.of("tap", "start", "resume"), player.actions,
                    "Do not race VLC's input start-time with another paused seek");
        }
    }

    @Test
    void aDiscThatStalledWhileOpeningCatchesUpToItsOwnServerClock() throws Exception {
        Player player = new Player();
        player.positionMillis = 8500;
        var disc = new StreamSpec.DiscClock(java.util.UUID.randomUUID(), () -> 10.0);
        try (AudioStream stream = NativeAudio.open(() -> player, spec(SOURCE, null, 0, 10, Streams.Channel.MIX, disc), System.nanoTime(), () -> false, null)) {
            assertEquals(-1, player.sought, "Input start-time is not interrupted while paused");
            long deadline = System.nanoTime() + 5_000_000_000L;
            while (player.sought < 0 && System.nanoTime() < deadline) {
                stream.read(96);
                Thread.sleep(20);
            }
            assertEquals(10000, player.sought, "A 1.5 second loading stall must catch up after playback resumes");
        }
    }

    @Test
    void speakerLinkedMidwayTapsThePlayerOfItsPlayback() throws Exception {
        URI source = URI.create("https://media.invalid/shared.mkv");
        List<Player> players = new ArrayList<>();
        Supplier<NativeAudio.Backend> open = () -> {
            Player player = new Player();
            players.add(player);
            return player;
        };
        long asked = System.nanoTime();
        AudioStream jukebox = NativeAudio.open(open, spec(source, null, 0, 0, Streams.Channel.MIX), asked, () -> false, null);
        // Linked 10 s later, when the server says the track is 10 s in.
        AudioStream speaker = NativeAudio.open(open, spec(source, null, 0, 10, Streams.Channel.RIGHT), asked + 10_000_000_000L, () -> false, null);
        assertEquals(1, players.size());
        assertEquals(List.of("tap", "start", "resume", "tap"), players.get(0).actions);
        assertEquals(Streams.Channel.RIGHT, players.get(0).channel);
        // The track started over: a playback of its own.
        AudioStream restarted = NativeAudio.open(open, spec(source, null, 0, 0, Streams.Channel.MIX), asked + 30_000_000_000L, () -> false, null);
        assertEquals(2, players.size());

        jukebox.close();
        assertEquals(0, players.get(0).releases.get(), "the speaker still plays it");
        speaker.close();
        assertEquals(1, players.get(0).releases.get());
        restarted.close();
        assertEquals(1, players.get(1).releases.get());
    }

    @Test
    void stereoPairStartsOnlyOnceBothSpeakersTapThePlayer() throws Exception {
        URI source = URI.create("https://media.invalid/kept.m4a");
        Player player = new Player();
        player.state = NativeAudio.Status.WAITING;
        long asked = System.nanoTime();
        var left = java.util.concurrent.CompletableFuture.supplyAsync(() -> open(() -> player, source, asked, Streams.Channel.LEFT));
        await(() -> player.actions.contains("start"));
        var right = java.util.concurrent.CompletableFuture.supplyAsync(() -> open(() -> fail("shares"), source, asked, Streams.Channel.RIGHT));
        // toArray holds the list's lock; streaming it doesn't, and the speakers add to it meanwhile.
        await(() -> java.util.Arrays.stream(player.actions.toArray()).filter("tap"::equals).count() == 2);
        player.state = VOD; // a kept file: ready at once
        left.get(5, java.util.concurrent.TimeUnit.SECONDS).close();
        right.get(5, java.util.concurrent.TimeUnit.SECONDS).close();
        assertEquals(List.of("tap", "start", "tap", "resume"), player.actions, "the right speaker taps before it plays");
        assertEquals(1, player.releases.get());
    }

    private static AudioStream open(Supplier<NativeAudio.Backend> players, URI source, long asked, Streams.Channel channel) {
        try {
            return NativeAudio.open(players, spec(source, JUKEBOX, 0, 0, channel), asked, () -> false, null);
        } catch (IOException error) {
            throw new java.io.UncheckedIOException(error);
        }
    }

    /** A stream of a playback of its own (a source nobody else plays), on {@code player}. */
    private static AudioStream own(Player player, double startSeconds, long asked, java.util.function.BooleanSupplier cancelled,
                                   Streams.Channel channel, java.util.concurrent.CompletableFuture<NativeAudio.Go> go)
            throws IOException {
        return NativeAudio.open(() -> player, spec(URI.create("https://media.invalid/" + java.util.UUID.randomUUID() + ".mkv"),
                null, 0, startSeconds, channel), asked, cancelled, go);
    }

    private static AudioStream own(Player player, double startSeconds, long asked, java.util.function.BooleanSupplier cancelled,
                                   Streams.Channel channel) throws IOException {
        return own(player, startSeconds, asked, cancelled, channel, null);
    }

    /** What the sound engine reads: a stream that has opened on {@code player}, which plays a video on demand. */
    private static NativeAudio.Owned playing(Player player) throws IOException {
        return (NativeAudio.Owned) own(player, 0, System.nanoTime(), () -> false, Streams.Channel.MIX);
    }

    /** Reads {@code stream} as the sound engine does until it gives nothing more; fails if it never ends. */
    private static void drain(NativeAudio.Owned stream) throws Exception {
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (stream.read(9600).remaining() > 0) {
            assertTrue(System.nanoTime() < deadline, "it never ends");
            Thread.sleep(5);
        }
    }

    private static void await(java.util.function.BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (!condition.getAsBoolean()) {
            assertTrue(System.nanoTime() < deadline, "timed out");
            Thread.sleep(5);
        }
    }

    @Test
    void speakerOfTheSameSourceJoinsHoweverFarTheServerLags() throws Exception {
        URI source = URI.create("https://media.invalid/lagging.mkv");
        List<Player> players = new ArrayList<>();
        Supplier<NativeAudio.Backend> open = () -> {
            Player player = new Player();
            players.add(player);
            return player;
        };
        BlockPos jukebox = new BlockPos(0, 64, 0);
        long asked = System.nanoTime();
        AudioStream left = NativeAudio.open(open, spec(source, jukebox, 0, 0, Streams.Channel.LEFT), asked, () -> false, null);
        // 60 s on, a server at 18 TPS says only 54 s have played.
        AudioStream right = NativeAudio.open(open, spec(source, jukebox, 0, 54, Streams.Channel.RIGHT), asked + 60_000_000_000L, () -> false, null);
        // Another source playing the same disc is a playback of its own.
        AudioStream other = NativeAudio.open(open, spec(source, new BlockPos(9, 64, 9), 0, 54, Streams.Channel.MIX),
                asked + 60_000_000_000L, () -> false, null);
        assertEquals(2, players.size());
        assertEquals(List.of("tap", "start", "resume", "tap"), players.get(0).actions);
        left.close();
        right.close();
        other.close();
    }

    @Test
    void freshSourceStartsAtItsBeginning() throws Exception {
        Player player = new Player();
        try (AudioStream ignored = own(player, 0, System.nanoTime() - 2_000_000_000L,
                () -> false, null)) {
            assertEquals(-1, player.sought);
        }
    }

    @Test
    void loadedPlayerWaitsPausedForTheServerToSayPlay() throws Exception {
        Player player = new Player();
        var go = new java.util.concurrent.CompletableFuture<NativeAudio.Go>();
        player.until = go;
        var opened = java.util.concurrent.CompletableFuture.supplyAsync(() -> {
            try {
                return own(player, 0, System.nanoTime(), () -> false, Streams.Channel.MIX, go);
            } catch (IOException error) {
                throw new java.io.UncheckedIOException(error);
            }
        });
        await(() -> player.sought == 0);
        go.complete(new NativeAudio.Go(0, System.nanoTime()));
        opened.get(5, java.util.concurrent.TimeUnit.SECONDS).close();
        assertFalse(player.early, "it played while the other listeners were still loading it");
        assertEquals(List.of("tap", "start", "seek", "resume"), player.actions, "from the top, with everyone");
    }

    @Test
    void slowerClientStartsWhereTheServerSays() throws Exception {
        Player player = new Player();
        // The others had it loaded 3 s before this one did.
        var go = java.util.concurrent.CompletableFuture.completedFuture(new NativeAudio.Go(3, System.nanoTime()));
        try (AudioStream ignored = own(player, 0, System.nanoTime(), () -> false, Streams.Channel.MIX, go)) {
            assertTrue(player.sought >= 3000 && player.sought < 3100);
        }
        Player inStep = new Player();
        var near = java.util.concurrent.CompletableFuture.completedFuture(new NativeAudio.Go(0.1, System.nanoTime()));
        try (AudioStream ignored = own(inStep, 0, System.nanoTime(), () -> false, Streams.Channel.MIX, near)) {
            assertEquals(-1, inStep.sought, "close enough: seeking would only stall it");
        }
    }

    @Test
    void liveSourceNeverSeeks() throws Exception {
        Player player = new Player();
        player.state = new NativeAudio.Status(true, true, true, false, false);
        try (AudioStream ignored = own(player, 50, System.nanoTime(), () -> false, Streams.Channel.MIX)) {
            assertEquals(-1, player.sought);
        }
    }

    @Test
    void unseekableSourceNeverSeeks() throws Exception {
        Player player = new Player();
        player.state = new NativeAudio.Status(true, false, false, false, false);
        try (AudioStream ignored = own(player, 50, System.nanoTime(), () -> false, Streams.Channel.MIX)) {
            assertEquals(-1, player.sought);
        }
    }

    @Test
    void cancellationBeforeOpeningReleasesWithoutStarting() {
        Player player = new Player();
        assertThrows(IOException.class, () -> own(player, 0, System.nanoTime(), () -> true, Streams.Channel.MIX));
        assertTrue(player.actions.isEmpty());
        assertEquals(1, player.releases.get());
    }

    @Test
    void cancellationDuringLoadingClosesTapAndPlayer() {
        Player player = new Player();
        player.state = NativeAudio.Status.WAITING;
        AtomicInteger checks = new AtomicInteger();
        assertThrows(IOException.class, () -> own(player, 0, System.nanoTime(),
                () -> checks.incrementAndGet() > 1, Streams.Channel.MIX));
        assertEquals(List.of("tap", "start"), player.actions);
        assertEquals(1, player.tap.closes.get());
        assertEquals(1, player.releases.get());
    }

    @Test
    void brokenSourceFailsAndReleasesWithoutHttpFallback() {
        Player player = new Player();
        player.state = NativeAudio.Status.BROKEN;
        IOException error = assertThrows(IOException.class, () -> own(player, 0,
                System.nanoTime(), () -> false, Streams.Channel.MIX));
        assertEquals("The native player could not open this source", error.getMessage());
        assertEquals(List.of("tap", "start"), player.actions);
        assertEquals(1, player.tap.closes.get());
        assertEquals(1, player.releases.get());
    }

    @Test
    void aSourceThatWouldNotOpenIsTriedAgain() throws Exception {
        // As a link the origin holds back for a moment: it opens on the third try.
        Player first = new Player();
        Player second = new Player();
        Player third = new Player();
        first.state = second.state = NativeAudio.Status.BROKEN;
        java.util.Iterator<Player> players = List.of(first, second, third).iterator();
        try (AudioStream stream = NativeAudio.retrying(() -> own(players.next(), 0, System.nanoTime(), () -> false,
                Streams.Channel.MIX), () -> false, 1, 1)) {
            assertEquals(List.of("tap", "start", "resume"), third.actions);
        }
        assertEquals(1, first.releases.get());
        assertEquals(1, second.releases.get());

        Player broken = new Player();
        broken.state = NativeAudio.Status.BROKEN;
        IOException error = assertThrows(IOException.class, () -> NativeAudio.retrying(() -> own(broken, 0,
                System.nanoTime(), () -> false, Streams.Channel.MIX), () -> false, 1));
        assertEquals("The native player could not open this source", error.getMessage());
        assertEquals(List.of("tap", "start", "tap", "start"), broken.actions, "once more, then it gives up");

        Player stopped = new Player();
        stopped.state = NativeAudio.Status.BROKEN;
        assertThrows(IOException.class, () -> NativeAudio.retrying(() -> own(stopped, 0, System.nanoTime(),
                () -> false, Streams.Channel.MIX), () -> true, 60_000));
        assertEquals(List.of("tap", "start"), stopped.actions, "a stopped stream doesn't wait to try again");
    }

    @Test
    void tapFailureStillReleasesOwner() {
        Player player = new Player(); player.failTap = true;
        assertThrows(IOException.class, () -> own(player, 0, System.nanoTime(),
                () -> false, null));
        assertEquals(1, player.releases.get());
        assertEquals(0, player.tap.closes.get());
    }

    @Test
    void nativeErrorDoesNotExposeSignedUrls() {
        Player player = new Player(); player.failStart = true;
        IOException error = assertThrows(IOException.class, () -> own(player, 0,
                System.nanoTime(), () -> false, Streams.Channel.MIX));
        assertEquals("Native playback failed to initialize", error.getMessage());
        assertEquals(1, player.tap.closes.get());
        assertEquals(1, player.releases.get());
    }

    @Test
    void concurrentCloseReleasesNativeOwnerExactlyOnce() throws Exception {
        Player player = new Player();
        NativeAudio.Owned owned = playing(player);
        CountDownLatch start = new CountDownLatch(1);
        List<Thread> threads = new ArrayList<>();
        for (int i = 0; i < 16; i++) {
            Thread thread = MsThreads.startThread(() -> {
                try { start.await(); } catch (InterruptedException error) { throw new AssertionError(error); }
                owned.close();
            });
            threads.add(thread);
        }
        start.countDown();
        for (Thread thread : threads) thread.join(2000);
        assertEquals(1, player.tap.closes.get());
        assertEquals(1, player.releases.get());
        assertEquals(0, owned.read(9600).remaining());
    }

    @Test
    void wrapperRetainsOpenAlScheduling() throws Exception {
        Player player = new Player();
        NativeAudio.Owned owned = playing(player);
        assertEquals(1200, owned.attach(200, 1000));
        assertFalse(owned.advancesWhilePaused());
        owned.close();

        Player videoPlayer = new Player();
        videoPlayer.tapped = new VlcAudio(new MediaTaps(() -> 0)).open(Streams.Channel.LEFT);
        NativeAudio.Owned video = playing(videoPlayer);
        assertTrue(video.advancesWhilePaused());
        video.close();
    }

    @Test
    void onlyTheEndOrABreakCountsAsDone() throws Exception {
        // Closed by the sound engine (its OpenAL source ran dry): not done, so the stream starts again.
        Player dropped = new Player();
        NativeAudio.Owned owned = playing(dropped);
        owned.read(9600);
        owned.close();
        assertFalse(owned.done());

        Player broken = new Player();
        NativeAudio.Owned interrupted = playing(broken);
        broken.state = NativeAudio.Status.BROKEN;
        assertThrows(IOException.class, () -> interrupted.read(9600));
        assertTrue(interrupted.done());

        Player ending = new Player();
        NativeAudio.Owned finished = playing(ending);
        ending.state = new NativeAudio.Status(true, false, true, true, false);
        drain(finished);
        assertTrue(finished.done());
    }

    @Test
    void failureAfterOpeningReleasesOwner() throws Exception {
        Player player = new Player();
        NativeAudio.Owned owned = playing(player);
        player.state = NativeAudio.Status.BROKEN;
        assertThrows(IOException.class, () -> owned.read(9600));
        owned.close();
        assertEquals(1, player.releases.get());
    }

    @Test
    void naturalEndDrainsTailThenSignalsEof() throws Exception {
        Player player = new Player();
        NativeAudio.Owned owned = playing(player);
        player.state = new NativeAudio.Status(false, false, false, true, false);
        assertTrue(owned.read(9600).remaining() > 0, "what was decoded still plays");
        drain(owned);
        assertEquals(1, player.releases.get());
    }

    @Test
    void seekableHttpVodIsNotClassifiedAsLive() {
        assertFalse(NativeAudio.classifyLive(false, true, 10_000, true));
    }

    @Test
    void explicitBroadcastOverridesFiniteNativeDuration() {
        assertTrue(NativeAudio.classifyLive(true, true, 10_000, true));
    }

    @Test
    void incompleteOrUnseekableMediaIsNotTreatedAsSeekableVod() {
        assertTrue(NativeAudio.classifyLive(false, false, 10_000, true));
        assertTrue(NativeAudio.classifyLive(false, true, 0, true));
        assertTrue(NativeAudio.classifyLive(false, true, 10_000, false));
    }

    /**
     * While a track loads, the server says 0 s to every stream of it: a side whose first speaker came 3 s after the
     * other's (walking into its range, chunks loading in after a rejoin) opened a player of its own, and the pair
     * played apart for the whole track. The server's load tells them together; another load is a restart.
     */
    @Test
    void sidesOfOneLoadShareAPlayerHoweverFarApartTheyCome() throws Exception {
        URI source = URI.create("https://media.invalid/loading.mkv");
        List<Player> players = new ArrayList<>();
        Supplier<NativeAudio.Backend> open = () -> {
            Player player = new Player();
            players.add(player);
            return player;
        };
        long asked = System.nanoTime();
        AudioStream left = NativeAudio.open(open, spec(source, JUKEBOX, 7, 0, Streams.Channel.LEFT), asked, () -> false,
                null);
        AudioStream right = NativeAudio.open(open, spec(source, JUKEBOX, 7, 0, Streams.Channel.RIGHT), asked + 3_000_000_000L, () -> false, null);
        assertEquals(1, players.size(), "one load, one player");
        AudioStream restarted = NativeAudio.open(open, spec(source, JUKEBOX, 8, 0, Streams.Channel.MIX), asked + 500_000_000L, () -> false, null);
        assertEquals(2, players.size(), "a new load is a new playback, however soon");
        left.close();
        right.close();
        restarted.close();
    }
}
