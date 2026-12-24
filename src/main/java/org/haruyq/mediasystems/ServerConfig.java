package org.haruyq.mediasystems;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.haruyq.mediasystems.p2p.Protocol;
import org.haruyq.mediasystems.platform.MsConfig;
import org.haruyq.mediasystems.platform.MsPlatform;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;

import io.netty.buffer.ByteBuf;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * The server config, synced to clients, and {@code /cms config ...}, with which operators read, change and reload it
 * without restarting.
 */
public final class ServerConfig {
    private static final MsConfig.Builder BUILDER = MsConfig.builder();
    public static final MsConfig.Value<List<? extends String>> ALLOWED_HOSTS = BUILDER
            .comment("Hosts (and their subdomains) a disc or image viewer may link to.")
            .defineListAllowEmpty("allowedHosts",
                    List.of("youtube.com", "youtu.be", "discordapp.com", "discordapp.net", "tver.jp"),
                    () -> "", o -> o instanceof String);
    private static MsConfig.Spec spec;
    private static final List<IntSetting> INT_SETTINGS = new ArrayList<>();
    private static final List<StunSetting> STUN_SETTINGS = new ArrayList<>();
    /** The file's name. */
    public static final String FILE = "cms-server.toml";

    private ServerConfig() {
    }

    /** A whole-number setting of this file, which {@code /cms config <key> <argument>} shows and sets. */
    public static MsConfig.IntValue intSetting(String key, String argument, String comment, int defaultValue,
            int min, int max) {
        MsConfig.IntValue value = BUILDER.comment(comment).defineInRange(key, defaultValue, min, max);
        INT_SETTINGS.add(new IntSetting(key, argument, value, min, max));
        return value;
    }

    /** A list of {@code stun:} URLs for direct P2P, editable via {@code /cms config <key> ...}. */
    public static MsConfig.Value<List<? extends String>> stunUrls(String key, String comment,
            List<String> defaultUrls) {
        MsConfig.Value<List<? extends String>> value = BUILDER.comment(comment)
                .defineListAllowEmpty(key, defaultUrls, () -> Protocol.DEFAULT_STUN_URL,
                        o -> o instanceof String url && Protocol.isValidStunUrl(url));
        STUN_SETTINGS.add(new StunSetting(key, value, List.copyOf(defaultUrls)));
        return value;
    }

    /** After every feature has added its settings. */
    static void register() {
        spec = BUILDER.build();
        spec.register(MsConfig.Side.SERVER, FILE, ServerConfig::onReload);
        NeoForge.EVENT_BUS.addListener(ServerConfig::registerCommand);
    }

    static void registerPayloads(PayloadRegistrar registrar) {
        registrar.playToClient(Changed.TYPE, Changed.CODEC, (payload, context) -> {
            // The integrated server's client already shares its config.
            if (MsPlatform.currentServer() == null) {
                spec.applyToml(payload.toml());
            }
        });
    }

    private static void registerCommand(RegisterCommandsEvent event) {
        LiteralArgumentBuilder<CommandSourceStack> config = Commands.literal("config")
                .then(Commands.literal("reload").executes(c -> reload(c.getSource())))
                .then(Commands.literal("allowedHosts")
                        .executes(c -> show(c, "allowedHosts", String.join(", ", ALLOWED_HOSTS.get())))
                        .then(Commands.literal("add")
                                .then(Commands.argument("host", StringArgumentType.word())
                                        .executes(c -> editHosts(c, true))))
                        .then(Commands.literal("remove")
                                .then(Commands.argument("host", StringArgumentType.word())
                                        .suggests((c, builder) -> SharedSuggestionProvider.suggest(
                                                ALLOWED_HOSTS.get().stream().map(String::valueOf), builder))
                                        .executes(c -> editHosts(c, false)))));
        for (StunSetting setting : STUN_SETTINGS) {
            config.then(Commands.literal(setting.key())
                    .executes(c -> show(c, setting.key(), String.join(", ", setting.value().get())))
                    .then(Commands.literal("add")
                            .then(Commands.argument("url", StringArgumentType.greedyString())
                                    .executes(c -> editStunUrls(c, setting, true))))
                    .then(Commands.literal("remove")
                            .then(Commands.argument("url", StringArgumentType.greedyString())
                                    .suggests((c, builder) -> SharedSuggestionProvider.suggest(
                                            setting.value().get().stream().map(String::valueOf), builder))
                                    .executes(c -> editStunUrls(c, setting, false))))
                    .then(Commands.literal("clear")
                            .executes(c -> setStunUrls(c, setting, List.of())))
                    .then(Commands.literal("reset")
                            .executes(c -> setStunUrls(c, setting, setting.defaults()))));
        }
        for (IntSetting setting : INT_SETTINGS) {
            config.then(Commands.literal(setting.key())
                    .executes(c -> show(c, setting.key(), setting.value().get()))
                    .then(Commands.argument(setting.argument(), IntegerArgumentType.integer(setting.min(), setting.max()))
                            .executes(c -> set(c, setting.value(), setting.key(),
                                    IntegerArgumentType.getInteger(c, setting.argument())))));
        }
        var root = event.getDispatcher().register(Commands.literal(MediaSystems.COMMAND)
                .requires(source -> source.hasPermission(2)).then(config));
        event.getDispatcher().register(Commands.literal(MediaSystems.LEGACY_COMMAND)
                .requires(source -> source.hasPermission(2)).redirect(root));
    }

    private static void onReload() {
        MinecraftServer server = MsPlatform.currentServer();
        if (server != null) {
            server.execute(ServerConfig::sync);
        }
    }

    private static int reload(CommandSourceStack source) {
        boolean applied;
        try {
            applied = spec.reloadFromDisk();
        } catch (IOException | RuntimeException e) {
            source.sendFailure(Component.translatable("media_systems.command.config.unreadable", e.getMessage()));
            return 0;
        }
        if (!applied) {
            source.sendFailure(Component.translatable("media_systems.command.config.invalid"));
            return 0;
        }
        sync();
        source.sendSuccess(() -> Component.translatable("media_systems.command.config.reloaded"), true);
        return 1;
    }

    private static int editStunUrls(CommandContext<CommandSourceStack> context, StunSetting setting, boolean add) {
        String raw = StringArgumentType.getString(context, "url").trim();
        String url = Protocol.normalizeStunUrl(raw);
        if (add && url == null) {
            context.getSource().sendFailure(Component.translatable("media_systems.command.config.stun.invalid", raw));
            return 0;
        }
        String target = url != null ? url : raw;
        List<String> urls = new ArrayList<>(setting.value().get());
        if (add && urls.size() >= Protocol.MAX_STUN_URLS && !urls.contains(target)) {
            context.getSource().sendFailure(Component.translatable("media_systems.command.config.stun.full",
                    Protocol.MAX_STUN_URLS));
            return 0;
        }
        boolean changed = add ? !urls.contains(target) && urls.add(target)
                : urls.remove(target) || (!target.equals(raw) && urls.remove(raw));
        String result = (add ? "added" : "removed") + (changed ? "" : ".unchanged");
        if (!changed) {
            context.getSource().sendFailure(Component.translatable("media_systems.command.config.stun." + result, target));
            return 0;
        }
        setting.value().set(urls);
        saved();
        context.getSource().sendSuccess(() -> Component.translatable("media_systems.command.config.stun." + result, target), true);
        return 1;
    }

    private static int setStunUrls(CommandContext<CommandSourceStack> context, StunSetting setting, List<String> urls) {
        setting.value().set(new ArrayList<>(urls));
        saved();
        String shown = urls.isEmpty() ? "(none)" : String.join(", ", urls);
        context.getSource().sendSuccess(() -> Component.translatable("media_systems.command.config.set", setting.key(), shown), true);
        return 1;
    }

    private static int editHosts(CommandContext<CommandSourceStack> context, boolean add) {
        String host = StringArgumentType.getString(context, "host").toLowerCase(Locale.ROOT);
        List<String> hosts = new ArrayList<>(ALLOWED_HOSTS.get());
        boolean changed = add ? !hosts.contains(host) && hosts.add(host) : hosts.remove(host);
        String result = (add ? "added" : "removed") + (changed ? "" : ".unchanged");
        if (!changed) {
            context.getSource().sendFailure(Component.translatable("media_systems.command.config.host." + result, host));
            return 0;
        }
        ALLOWED_HOSTS.set(hosts);
        saved();
        context.getSource().sendSuccess(() -> Component.translatable("media_systems.command.config.host." + result, host), true);
        return 1;
    }

    private static <T> int set(CommandContext<CommandSourceStack> context, MsConfig.Value<T> value,
            String key, T newValue) {
        value.set(newValue);
        saved();
        context.getSource().sendSuccess(() -> Component.translatable("media_systems.command.config.set", key, String.valueOf(newValue)), true);
        return 1;
    }

    private static int show(CommandContext<CommandSourceStack> context, String key, Object value) {
        context.getSource().sendSuccess(() -> Component.translatable("media_systems.command.config.value", key, String.valueOf(value)), false);
        return 1;
    }

    private static void saved() {
        spec.save();
        sync();
    }

    private static void sync() {
        PacketDistributor.sendToAllPlayers(new Changed(spec.toToml()));
    }

    static java.nio.file.Path filePath() {
        return spec.filePath();
    }

    private record IntSetting(String key, String argument, MsConfig.IntValue value, int min, int max) {
    }

    private record StunSetting(String key, MsConfig.Value<List<? extends String>> value, List<String> defaults) {
    }

    record Changed(String toml) implements CustomPacketPayload {
        static final Type<Changed> TYPE = new Type<>(MediaSystems.id("server_config"));
        static final StreamCodec<ByteBuf, Changed> CODEC =
                ByteBufCodecs.stringUtf8(1 << 20).map(Changed::new, Changed::toml);

        @Override
        public Type<Changed> type() {
            return TYPE;
        }
    }
}
