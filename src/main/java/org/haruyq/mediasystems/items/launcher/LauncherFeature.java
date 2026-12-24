package org.haruyq.mediasystems.items.launcher;

import static org.haruyq.mediasystems.MediaSystems.BLOCKS;
import static org.haruyq.mediasystems.MediaSystems.ENTITIES;
import static org.haruyq.mediasystems.MediaSystems.ITEMS;
import static org.haruyq.mediasystems.MediaSystems.MOD_ID;
import static org.haruyq.mediasystems.MediaSystems.SOUNDS;
import static org.haruyq.mediasystems.MediaSystems.id;

import java.util.List;
import java.util.function.Supplier;

import org.haruyq.mediasystems.Feature;

import com.mojang.serialization.Codec;

import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import org.haruyq.mediasystems.platform.BlockEntry;
import org.haruyq.mediasystems.platform.MsItemData;
import org.haruyq.mediasystems.platform.PacketCodecs;
import org.haruyq.mediasystems.platform.RegistryEntry;
import org.haruyq.mediasystems.platform.ItemEntry;

public final class LauncherFeature implements Feature {
    /** The disc launcher stores original individual discs, not lossy item identifiers. */
    public static final MsItemData.Key<DiscPlayback> DISC_PLAYBACK = MsItemData.registerStream(
            "disc_playback", DiscPlayback.CODEC, DiscPlayback.STREAM_CODEC);
    public static final MsItemData.Key<List<ItemStack>> LAUNCHER_LOADED = MsItemData.register(
            "launcher_loaded", ItemStack.CODEC.listOf(), PacketCodecs.ITEM_STACK_LIST);
    public static final MsItemData.Key<List<ItemStack>> LAUNCHER_RESERVED = MsItemData.register(
            "launcher_reserved", ItemStack.CODEC.listOf(), PacketCodecs.ITEM_STACK_LIST);
    public static final MsItemData.Key<Long> LAUNCHER_RELOAD_START = MsItemData.register(
            "launcher_reload_start", Codec.LONG, PacketCodecs.VAR_LONG);
    public static final MsItemData.Key<Long> LAUNCHER_SHOT_AT = MsItemData.register(
            "launcher_shot_at", Codec.LONG, PacketCodecs.VAR_LONG);
    /**
     * What a disc cell held before batteries replaced cells: its disc and start time. A cell loads as a battery that
     * still carries them, and gives its disc back the first time it is carried (BatteryItem#settleLegacy). They stay
     * registered so that such a stack still loads.
     */
    public static final MsItemData.Key<MsItemData.ItemSlots> CELL_MASTER = MsItemData.registerSlots("cell_master");
    public static final MsItemData.Key<Integer> CELL_START_SECONDS = MsItemData.register(
            "cell_start_seconds", Codec.INT, PacketCodecs.VAR_INT);
    /** The installed batteries, one per slot; a slot without one is empty. A launcher's one cell loads as slot 0. */
    public static final MsItemData.Key<MsItemData.ItemSlots> LAUNCHER_BATTERIES = MsItemData.registerSlots("launcher_cell");
    /** Batteries on their way in during a reload, each in the slot it goes to. */
    public static final MsItemData.Key<MsItemData.ItemSlots> LAUNCHER_PENDING = MsItemData.registerSlots("launcher_pending_cell");
    public static final MsItemData.Key<Boolean> LAUNCHER_EJECT_ONLY = MsItemData.register(
            "launcher_eject_only", Codec.BOOL, PacketCodecs.BOOL);
    /** Kept registered so launchers saved with a removed Predictive Aim Module still load cleanly; stripped on tick. */
    public static final MsItemData.Key<Boolean> LAUNCHER_AIM_MODULE = MsItemData.register(
            "launcher_aim_module", Codec.BOOL, PacketCodecs.BOOL);

    public static final RegistryEntry<SoundEvent> DISC_FIRE_SOUND =
            SOUNDS.register("disc_fire", () -> SoundEvent.createVariableRangeEvent(id("disc_fire")));
    public static final RegistryEntry<SoundEvent> DISC_LATCH_SOUND =
            SOUNDS.register("disc_latch", () -> SoundEvent.createVariableRangeEvent(id("disc_latch")));
    public static final RegistryEntry<SoundEvent> DISC_INSERT_SOUND =
            SOUNDS.register("disc_insert", () -> SoundEvent.createVariableRangeEvent(id("disc_insert")));
    public static final RegistryEntry<SoundEvent> DISC_CHARGE_SOUND =
            SOUNDS.register("disc_charge", () -> SoundEvent.createVariableRangeEvent(id("disc_charge")));

    public static final BlockEntry<ReloadGlowBlock> RELOAD_GLOW = BLOCKS.register("reload_glow", () -> new ReloadGlowBlock(
            BlockBehaviour.Properties.of().air().noCollission().noOcclusion().noLootTable().replaceable()
                    .strength(-1, 3600000).lightLevel(state -> 15)));
    public static final ItemEntry<DiscLauncherItem> DISC_LAUNCHER = ITEMS.register("disc_launcher",
            () -> new DiscLauncherItem(new Item.Properties().stacksTo(1)));
    public static final RegistryEntry<EntityType<DiscProjectile>> DISC_PROJECTILE =
            ENTITIES.register("disc_projectile", () -> EntityType.Builder.<DiscProjectile>of(
                    DiscProjectile::new, MobCategory.MISC).sized(.35f, .12f)
                    .clientTrackingRange(10).updateInterval(1).build(MOD_ID + ":disc_projectile"));

    @Override
    public void register(IEventBus modBus) {
        NeoForge.EVENT_BUS.register(DiscLauncherTrigger.class);
        NeoForge.EVENT_BUS.register(DiscProjectileLifecycle.class);
    }

    @Override
    public void registerPayloads(PayloadRegistrar registrar) {
        DiscLauncherReloadPacket.registerPayloads(registrar);
        DiscLauncherTrigger.register(registrar);
        LauncherFeedback.register(registrar);
    }
}
