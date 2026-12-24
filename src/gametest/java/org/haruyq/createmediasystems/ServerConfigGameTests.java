package org.haruyq.createmediasystems;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.haruyq.createmediasystems.blocks.video.VideoFeature;
import org.haruyq.createmediasystems.p2p.P2pFeature;
import org.haruyq.createmediasystems.p2p.Protocol;
import org.haruyq.createmediasystems.stream.Streams;
import org.haruyq.createmediasystems.stream.TitleCache;
import org.haruyq.createmediasystems.stream.UrlPolicy;

import com.mojang.brigadier.exceptions.CommandSyntaxException;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(CreateMediaSystems.MOD_ID)
@PrefixGameTestTemplate(false)
public class ServerConfigGameTests {
    @GameTest(template = "empty")
    public static void configCommandEditsSavesAndReloads(GameTestHelper helper) throws Exception {
        var server = helper.getLevel().getServer();
        CommandSourceStack source = server.createCommandSourceStack().withSuppressedOutput();
        Path file = ServerConfig.file().getFullPath();
        String original = Files.readString(file);
        try {
            helper.assertTrue(P2pFeature.stunUrls().equals(List.of(Protocol.DEFAULT_STUN_URL)),
                    "default STUN is Cloudflare");
            helper.assertTrue(run(source, "config allowedHosts add Example.ORG") > 0, "the host is added");
            helper.assertTrue(UrlPolicy.isAllowed("https://www.example.org/a"), "added host is allowed");
            helper.assertTrue(run(source, "config remoteRange 99") > 0, "the range is set");
            helper.assertTrue(VideoFeature.REMOTE_RANGE.get() == 99, "remoteRange set");

            helper.assertTrue(run(source, "config p2pStunUrls add STUN:stun.l.google.com:19302") > 0, "custom stun URL is added and normalized");
            helper.assertTrue(run(source, "config p2pStunUrls add turn:relay.example.org:3478") == 0, "TURN URL is refused");
            helper.assertTrue(run(source, "config p2pStunUrls add stun::3478") == 0, "malformed STUN URL without host is refused");
            helper.assertTrue(run(source, "config p2pStunUrls add stun:example.org:99999") == 0, "out-of-range STUN port is refused");
            helper.assertTrue(P2pFeature.stunUrls().equals(List.of(Protocol.DEFAULT_STUN_URL, "stun:stun.l.google.com:19302")),
                    "STUN list updated: " + P2pFeature.stunUrls());
            helper.assertTrue(run(source, "config p2pStunUrls remove " + Protocol.DEFAULT_STUN_URL) > 0, "default STUN can be removed");
            helper.assertTrue(P2pFeature.stunUrls().equals(List.of("stun:stun.l.google.com:19302")), "overridden STUN stands");
            helper.assertTrue(run(source, "config p2pStunUrls clear") > 0, "LAN-only empty list allowed");
            helper.assertTrue(P2pFeature.stunUrls().isEmpty(), "STUN list is empty");
            helper.assertTrue(run(source, "config p2pStunUrls reset") > 0, "reset restores default");
            helper.assertTrue(P2pFeature.stunUrls().equals(List.of(Protocol.DEFAULT_STUN_URL)), "back to Cloudflare");

            String saved = Files.readString(file);
            helper.assertTrue(saved.contains("example.org") && saved.contains("remoteRange = 99"), "saved to file");

            Files.writeString(file, saved.replace("remoteRange = 99", "remoteRange = 7"));
            helper.assertTrue(run(source, "config reload") > 0, "the file is read again");
            helper.assertTrue(VideoFeature.REMOTE_RANGE.get() == 7, "reload reads the file");

            helper.assertTrue(run(source, "config allowedHosts remove example.org") > 0, "the host is removed");
            helper.assertFalse(UrlPolicy.isAllowed("https://www.example.org/a"), "removed host is rejected");
        } finally {
            Files.writeString(file, original);
            run(source, "config reload");
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void sqliteTitleCachePersistsTitlesAndDurationsOnServer(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        Path db = TitleCache.dbPath(server);
        helper.assertTrue(Files.isRegularFile(db), "SQLite title DB was created at " + db);
        String url = "https://www.youtube.com/watch?v=gametestsqlite";
        TitleCache.put(url, "SQLite Cached Track", 215.5);
        var entry = TitleCache.get(url);
        helper.assertTrue(entry.isPresent(), "title found in cache");
        helper.assertTrue("SQLite Cached Track".equals(entry.get().title()), "title matches");
        helper.assertTrue(Math.abs(Streams.duration(url) - 215.5) < 0.01, "duration served from cache");
        var info = Streams.info(url).join();
        helper.assertTrue("SQLite Cached Track".equals(info.title()) && info.duration() != null
                && Math.abs(info.duration() - 215.5) < 0.01, "Streams.info reads SQLite cache");
        helper.succeed();
    }

    /** Runs {@code command} under the mod's command; one it doesn't know throws. */
    private static int run(CommandSourceStack source, String command) throws CommandSyntaxException {
        return source.getServer().getCommands().getDispatcher().execute(CreateMediaSystems.COMMAND + " " + command, source);
    }
}
