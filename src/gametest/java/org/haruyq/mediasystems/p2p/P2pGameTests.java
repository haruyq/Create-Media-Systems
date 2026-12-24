package org.haruyq.mediasystems.p2p;

import org.haruyq.mediasystems.platform.MsLists;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import org.haruyq.mediasystems.MediaSystems;
import org.haruyq.mediasystems.VideoPlayerGameTests;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(MediaSystems.MOD_ID)
@PrefixGameTestTemplate(false)
public class P2pGameTests {
    @GameTest(template = "empty")
    public static void serverEnforcesCooldownAndClearsStateOnLeave(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(1, 2, 1));
        List<CustomPacketPayload> hostPackets = new ArrayList<>();
        ServerPlayer host = VideoPlayerGameTests.listener(level, pos, hostPackets);
        AtomicLong clock = new AtomicLong(10_000_000_000L);
        var prevClock = P2p.clock;
        P2p.clock = clock::get;
        try {
            // First HOST request opens a session with default Cloudflare STUN.
            P2p.request(host, new P2p.Request(P2p.Action.HOST, 1, ""));
            helper.assertTrue(!hostPackets.isEmpty() && MsLists.last(hostPackets) instanceof P2p.Session,
                    "first HOST request must return Session: " + hostPackets);
            P2p.Session first = (P2p.Session) MsLists.last(hostPackets);
            helper.assertTrue(first.session().host() && first.session().stunUrls().equals(List.of(Protocol.DEFAULT_STUN_URL)),
                    "session carries host flag and configured STUN URLs: " + first);

            // Second HOST within 3 s cooldown returns Notice and leaves the first session alive.
            clock.addAndGet(1_000_000_000L);
            P2p.request(host, new P2p.Request(P2p.Action.HOST, 2, ""));
            helper.assertTrue(MsLists.last(hostPackets) instanceof P2p.Notice notice && notice.request() == 2,
                    "second HOST within cooldown must return Notice(2): " + hostPackets);

            // After cooldown elapses, re-hosting succeeds with a newer monotonic sessionId.
            clock.addAndGet(P2p.COOLDOWN_NANOS);
            P2p.request(host, new P2p.Request(P2p.Action.HOST, 3, ""));
            helper.assertTrue(MsLists.last(hostPackets) instanceof P2p.Session second
                    && second.session().sessionId() > first.session().sessionId(),
                    "re-hosting after cooldown must open a newer session: " + hostPackets);

            // Joining a non-existent player name fails cleanly with Notice.
            P2p.request(host, new P2p.Request(P2p.Action.JOIN, 4, "NoSuchPlayer999"));
            helper.assertTrue(MsLists.last(hostPackets) instanceof P2p.Notice notice && notice.request() == 4,
                    "joining unknown player must return Notice(4): " + hostPackets);

            // Leaving frees the host's room.
            P2p.request(host, new P2p.Request(P2p.Action.LEAVE, 3, ""));
            helper.assertTrue(MsLists.last(hostPackets) instanceof P2p.Closed,
                    "leaving hosted session must close room: " + hostPackets);
        } finally {
            P2p.logout(host.getUUID());
            P2p.clock = prevClock;
            level.removePlayerImmediately(host, Entity.RemovalReason.DISCARDED);
        }
        helper.succeed();
    }
}
