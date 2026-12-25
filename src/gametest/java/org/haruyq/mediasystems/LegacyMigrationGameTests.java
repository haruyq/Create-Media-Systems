package org.haruyq.mediasystems;

import java.util.List;

import org.haruyq.mediasystems.amp.AmpFeature;
import org.haruyq.mediasystems.amp.AmpRegistry;
import org.haruyq.mediasystems.blocks.audio.AudioFeature;
import org.haruyq.mediasystems.blocks.broadcast.BroadcastBaseBlock;
import org.haruyq.mediasystems.blocks.broadcast.BroadcastFeature;
import org.haruyq.mediasystems.blocks.video.VideoFeature;
import org.haruyq.mediasystems.blocks.video.VideoPlayerBlock;
import org.haruyq.mediasystems.items.partybox.stage320.PartyBoxEntity;
import org.haruyq.mediasystems.items.partybox.stage320.PartyBoxFeature;
import org.haruyq.mediasystems.items.power.PowerFeature;
import org.haruyq.mediasystems.pedalboard.PedalBlockEntity;
import org.haruyq.mediasystems.pedalboard.PedalRegistry;
import org.haruyq.mediasystems.pedalboard.PedalState;
import org.haruyq.mediasystems.pedalboard.PedalboardFeature;
import org.haruyq.mediasystems.platform.MsItemData;
import org.haruyq.mediasystems.platform.RegistryEntry;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/**
 * End-to-end live-server verification that worlds saved under {@code create_media_systems} (1.x) or {@code disksb}
 * (0.x) seamlessly migrate all registry entries, item stacks, data components, block states, block entities, and
 * entities into {@code media_systems} (2.0).
 */
@GameTestHolder(MediaSystems.MOD_ID)
@PrefixGameTestTemplate(false)
public final class LegacyMigrationGameTests {

    @GameTest(template = "empty")
    public static void allRegistryEntriesResolveFromBothLegacyNamespaces(GameTestHelper helper) {
        assertAllAliased(helper, MediaSystems.BLOCKS.getEntries(), BuiltInRegistries.BLOCK);
        assertAllAliased(helper, MediaSystems.ITEMS.getEntries(), BuiltInRegistries.ITEM);
        assertAllAliased(helper, MediaSystems.BLOCK_ENTITIES.getEntries(), BuiltInRegistries.BLOCK_ENTITY_TYPE);
        assertAllAliased(helper, MediaSystems.ENTITIES.getEntries(), BuiltInRegistries.ENTITY_TYPE);
        for (MsItemData.Key<?> key : MsItemData.allKeys()) {
            var expected = key.get();
            String path = key.getId().getPath();
            for (String legacyNs : MediaSystems.LEGACY_IDS) {
                ResourceLocation oldId = ResourceLocation.fromNamespaceAndPath(legacyNs, path);
                helper.assertTrue(BuiltInRegistries.DATA_COMPONENT_TYPE.get(oldId) == expected,
                        "Component alias failed: " + oldId);
            }
        }
        assertAllAliased(helper, MediaSystems.SOUNDS.getEntries(), BuiltInRegistries.SOUND_EVENT);
        for (String att : List.of("jukebox_settings", "jukebox_clock", "note_block_locks",
                "insulation_sheets", "instrument_wear", "source_id")) {
            var expected = NeoForgeRegistries.ATTACHMENT_TYPES.get(MediaSystems.id(att));
            helper.assertTrue(expected != null, "Missing attachment: " + att);
            for (String legacyNs : MediaSystems.LEGACY_IDS) {
                ResourceLocation oldId = ResourceLocation.fromNamespaceAndPath(legacyNs, att);
                helper.assertTrue(NeoForgeRegistries.ATTACHMENT_TYPES.get(oldId) == expected,
                        "Attachment alias failed: " + oldId);
            }
        }

        // Special legacy aliases across all three namespaces
        for (String ns : List.of("media_systems", "create_media_systems", "disksb")) {
            for (String oldBattery : List.of("partybox_battery", "copper_disc_cell", "brass_disc_cell",
                    "diamond_disc_cell", "netherite_disc_cell", "resonant_disc_cell", "chemi_disc_cell")) {
                ResourceLocation alias = ResourceLocation.fromNamespaceAndPath(ns, oldBattery);
                helper.assertTrue(BuiltInRegistries.ITEM.get(alias) == PowerFeature.BATTERY.get(),
                        "Legacy power alias did not resolve to battery: " + alias);
            }
            ResourceLocation oldMt2Be = ResourceLocation.fromNamespaceAndPath(ns, "boss_mt_2");
            helper.assertTrue(BuiltInRegistries.BLOCK_ENTITY_TYPE.get(oldMt2Be) == PedalboardFeature.PEDAL_ENTITY.get(),
                    "Legacy boss_mt_2 block entity did not resolve to pedal: " + oldMt2Be);
        }
        helper.succeed();
    }

    private static <T> void assertAllAliased(GameTestHelper helper,
                                             java.util.Collection<? extends RegistryEntry<? extends T>> entries,
                                             Registry<T> registry) {
        for (RegistryEntry<? extends T> holder : entries) {
            T expected = holder.get();
            String path = holder.getId().getPath();
            for (String legacyNs : MediaSystems.LEGACY_IDS) {
                ResourceLocation oldId = ResourceLocation.fromNamespaceAndPath(legacyNs, path);
                T resolved = registry.get(oldId);
                helper.assertTrue(resolved == expected,
                        "Alias failed for " + registry.key().location() + " " + oldId + " -> expected " + holder.getId());
            }
        }
    }

    private static <T> void assertAllAliased(GameTestHelper helper, DeferredRegister<T> register, Registry<T> registry) {
        for (DeferredHolder<T, ? extends T> holder : register.getEntries()) {
            T expected = holder.get();
            String path = holder.getId().getPath();
            for (String legacyNs : MediaSystems.LEGACY_IDS) {
                ResourceLocation oldId = ResourceLocation.fromNamespaceAndPath(legacyNs, path);
                T resolved = registry.get(oldId);
                helper.assertTrue(resolved == expected,
                        "Alias failed for " + registry.key().location() + " " + oldId + " -> expected " + holder.getId());
            }
        }
    }

    @GameTest(template = "empty")
    public static void legacyItemStacksAndDataComponentsDeserializeIntact(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var lookup = level.registryAccess();

        // 1. Custom Disc saved under create_media_systems with legacy url data component
        CompoundTag discTag = new CompoundTag();
        discTag.putString("id", "create_media_systems:custom_disc");
        discTag.putInt("count", 1);
        CompoundTag discComps = new CompoundTag();
        discComps.putString("create_media_systems:url", "https://www.youtube.com/watch?v=migrationTest");
        discTag.put("components", discComps);
        ItemStack disc = ItemStack.parse(lookup, discTag).orElseThrow();
        helper.assertTrue(disc.is(AudioFeature.CUSTOM_DISC.get()), "Custom disc item migrated");
        helper.assertTrue("https://www.youtube.com/watch?v=migrationTest".equals(disc.get(AudioFeature.URL.get())),
                "Custom disc URL component migrated: " + disc.get(AudioFeature.URL.get()));

        // 2. Legacy battery alias with legacy cell_energy component
        CompoundTag batteryTag = new CompoundTag();
        batteryTag.putString("id", "create_media_systems:partybox_battery");
        batteryTag.putInt("count", 1);
        CompoundTag battComps = new CompoundTag();
        battComps.putInt("create_media_systems:cell_energy", 98765);
        batteryTag.put("components", battComps);
        ItemStack battery = ItemStack.parse(lookup, batteryTag).orElseThrow();
        helper.assertTrue(battery.is(PowerFeature.BATTERY.get()), "Legacy partybox_battery migrated to battery");
        helper.assertTrue(Integer.valueOf(98765).equals(battery.get(PowerFeature.ENERGY.get())),
                "Legacy cell_energy preserved: " + battery.get(PowerFeature.ENERGY.get()));

        // 3. Pedal item with embedded create_media_systems:boss_mt_2 PedalState component
        CompoundTag pedalTag = new CompoundTag();
        pedalTag.putString("id", "create_media_systems:boss_mt_2");
        pedalTag.putInt("count", 1);
        CompoundTag pedalStateNbt = new CompoundTag();
        pedalStateNbt.putString("id", "create_media_systems:boss_mt_2");
        pedalStateNbt.putBoolean("enabled", true);
        pedalStateNbt.put("controls", new IntArrayTag(new int[] {77, 50, 50, 50, 50, 88}));
        CompoundTag pedalComps = new CompoundTag();
        pedalComps.put("create_media_systems:pedal_state", pedalStateNbt);
        pedalTag.put("components", pedalComps);
        ItemStack pedal = ItemStack.parse(lookup, pedalTag).orElseThrow();
        PedalState state = pedal.get(PedalboardFeature.PEDAL_STATE.get());
        helper.assertTrue(pedal.is(PedalboardFeature.METAL_ZONE_ITEM.get()) && state != null
                && state.pedalId().equals(PedalRegistry.METAL_ZONE_ID) && state.value(0) == 77 && state.value(5) == 88,
                "Pedal item and PedalState component migrated intact");

        // 4. Amp item with embedded create_media_systems:marshall_jcm800 AmpState component
        CompoundTag ampTag = new CompoundTag();
        ampTag.putString("id", "create_media_systems:marshall_jcm800");
        ampTag.putInt("count", 1);
        CompoundTag ampStateNbt = new CompoundTag();
        ampStateNbt.putString("id", "create_media_systems:marshall_jcm800");
        ampStateNbt.put("values", new IntArrayTag(new int[] {1, 1, 55, 60, 70, 65, 80, 95}));
        CompoundTag ampComps = new CompoundTag();
        ampComps.put("create_media_systems:amp_state", ampStateNbt);
        ampTag.put("components", ampComps);
        ItemStack amp = ItemStack.parse(lookup, ampTag).orElseThrow();
        var ampState = amp.get(AmpFeature.AMP_STATE.get());
        helper.assertTrue(amp.is(AmpFeature.MARSHALL_JCM800_ITEM.get()) && ampState != null
                && ampState.ampId().equals(AmpRegistry.MARSHALL_JCM800_ID) && ampState.value(7) == 95,
                "Amp item and AmpState component migrated intact");

        // 5. Ancient disksb item
        CompoundTag oldSpeakerTag = new CompoundTag();
        oldSpeakerTag.putString("id", "disksb:speaker");
        oldSpeakerTag.putInt("count", 3);
        ItemStack speaker = ItemStack.parse(lookup, oldSpeakerTag).orElseThrow();
        helper.assertTrue(speaker.is(AudioFeature.SPEAKER_ITEM.get()) && speaker.getCount() == 3,
                "disksb:speaker migrated intact");

        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void legacyBlockStatesBlockEntitiesAndEntitiesLoadIntact(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        HolderGetter<Block> blockLookup = level.holderLookup(Registries.BLOCK);

        // 1. Broadcast base saved under create_media_systems WITHOUT the new powered property defaults to powered=true
        CompoundTag baseStateTag = new CompoundTag();
        baseStateTag.putString("Name", "create_media_systems:broadcast_base");
        BlockState baseState = NbtUtils.readBlockState(blockLookup, baseStateTag);
        helper.assertTrue(baseState.is(BroadcastFeature.BASE.get()) && baseState.getValue(BroadcastBaseBlock.POWERED),
                "Legacy broadcast_base migrated and defaulted to powered=true: " + baseState);

        // 2. Blu-ray player BlockState + BlockEntity saved with Volume under create_media_systems
        CompoundTag playerStateTag = new CompoundTag();
        playerStateTag.putString("Name", "create_media_systems:blu_ray_player");
        BlockState playerState = NbtUtils.readBlockState(blockLookup, playerStateTag);
        helper.assertTrue(playerState.is(VideoFeature.VIDEO_PLAYER.get()), "Legacy blu_ray_player block state migrated");

        BlockPos pos = helper.absolutePos(new BlockPos(2, 2, 2));
        CompoundTag playerBeTag = new CompoundTag();
        playerBeTag.putString("id", "create_media_systems:blu_ray_player");
        playerBeTag.putInt("x", pos.getX());
        playerBeTag.putInt("y", pos.getY());
        playerBeTag.putInt("z", pos.getZ());
        playerBeTag.putInt("Volume", 65);
        BlockEntity loadedPlayer = BlockEntity.loadStatic(pos, playerState, playerBeTag, level.registryAccess());
        helper.assertTrue(loadedPlayer instanceof VideoPlayerBlock.Entity vp && Math.abs(vp.volume() - 0.65f) < 0.001f,
                "Legacy blu_ray_player BlockEntity migrated with saved Volume=65");

        // 3. Legacy boss_mt_2 BlockEntity ID migrates to unified PedalBlockEntity
        BlockPos pedalPos = helper.absolutePos(new BlockPos(3, 2, 2));
        BlockState pedalBlockState = PedalboardFeature.METAL_ZONE.get().defaultBlockState();
        CompoundTag pedalBeTag = new CompoundTag();
        pedalBeTag.putString("id", "create_media_systems:boss_mt_2");
        pedalBeTag.putInt("x", pedalPos.getX());
        pedalBeTag.putInt("y", pedalPos.getY());
        pedalBeTag.putInt("z", pedalPos.getZ());
        CompoundTag innerState = new CompoundTag();
        innerState.putString("Id", "create_media_systems:boss_mt_2");
        innerState.putBoolean("Enabled", true);
        innerState.putIntArray("Controls", new int[] {42, 50, 50, 50, 50, 84});
        pedalBeTag.put("Pedal", innerState);
        BlockEntity loadedPedal = BlockEntity.loadStatic(pedalPos, pedalBlockState, pedalBeTag, level.registryAccess());
        helper.assertTrue(loadedPedal instanceof PedalBlockEntity pe
                && pe.pedalState().pedalId().equals(PedalRegistry.METAL_ZONE_ID)
                && pe.pedalState().value(0) == 42 && pe.pedalState().value(5) == 84,
                "Legacy boss_mt_2 BlockEntity migrated to PedalBlockEntity");

        // 4. Placed PartyBoxEntity saved under create_media_systems:partybox_stage_320 with legacy disc & battery
        CompoundTag discTag = new CompoundTag();
        discTag.putString("id", "create_media_systems:custom_disc");
        discTag.putInt("count", 1);
        CompoundTag battTag = new CompoundTag();
        battTag.putString("id", "create_media_systems:partybox_battery");
        battTag.putInt("count", 1);
        CompoundTag battComps = new CompoundTag();
        battComps.putInt("create_media_systems:cell_energy", 55000);
        battTag.put("components", battComps);

        CompoundTag entityTag = new CompoundTag();
        entityTag.putString("id", "create_media_systems:partybox_stage_320");
        entityTag.put("Disc", discTag);
        entityTag.put("Battery", battTag);
        entityTag.putInt("Energy", 55000);
        Entity entity = EntityType.create(entityTag, level).orElseThrow();
        helper.assertTrue(entity instanceof PartyBoxEntity box
                && box.getType() == PartyBoxFeature.PARTYBOX_ENTITY.get()
                && box.disc().is(AudioFeature.CUSTOM_DISC.get())
                && box.battery().is(PowerFeature.BATTERY.get())
                && box.energy() == 55000,
                "Legacy PartyBoxEntity migrated with disc, battery, and energy intact");

        helper.succeed();
    }
}
