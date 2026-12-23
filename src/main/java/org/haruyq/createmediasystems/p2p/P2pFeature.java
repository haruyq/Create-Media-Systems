package org.haruyq.createmediasystems.p2p;

import java.util.List;

import org.haruyq.createmediasystems.Feature;
import org.haruyq.createmediasystems.ServerConfig;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

public final class P2pFeature implements Feature {
    /** STUN servers players use to find their public address for direct P2P (default: Cloudflare). Never TURN. */
    public static final ModConfigSpec.ConfigValue<List<? extends String>> STUN_URLS = ServerConfig.stunUrls(
            "p2pStunUrls",
            "STUN servers players use for direct P2P NAT traversal (default: stun:stun.cloudflare.com:3478). Empty is enough on a LAN. Only stun: URLs are accepted; TURN relays are never allowed.",
            List.of(Protocol.DEFAULT_STUN_URL));

    /** Validated STUN URLs currently configured on this server (default Cloudflare when config is not loaded). */
    public static List<String> stunUrls() {
        List<? extends String> configured;
        try {
            configured = STUN_URLS.get();
        } catch (RuntimeException notLoaded) {
            return List.of(Protocol.DEFAULT_STUN_URL);
        }
        return configured.stream()
                .map(Protocol::normalizeStunUrl)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .limit(Protocol.MAX_STUN_URLS)
                .toList();
    }

    @Override
    public void register(IEventBus modBus) {
        P2p.register();
    }

    @Override
    public void registerPayloads(PayloadRegistrar registrar) {
        P2p.registerPayloads(registrar);
    }
}
