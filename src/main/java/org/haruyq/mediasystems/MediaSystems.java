package org.haruyq.mediasystems;

import java.util.List;

import org.haruyq.mediasystems.platform.MsBlockRegistry;
import org.haruyq.mediasystems.platform.MsCompat;
import org.haruyq.mediasystems.platform.MsEvents;
import org.haruyq.mediasystems.platform.MsItemRegistry;
import org.haruyq.mediasystems.platform.MsNetwork;
import org.haruyq.mediasystems.platform.MsPlatform;
import org.haruyq.mediasystems.platform.MsRegistry;
import org.jetbrains.annotations.Nullable;

//? if >=1.21 {
import net.minecraft.advancements.CriterionTrigger;
//?}
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.level.block.entity.BlockEntityType;

public final class MediaSystems {
    public static final String MOD_ID = "media_systems";
    /** The mod's original id before Create: Media Systems. */
    public static final String LEGACY_ID = "disksb";
    /** The mod's 1.x id before going standalone as Media Systems 2.0. */
    public static final String LEGACY_CREATE_ID = "create_media_systems";
    /** Legacy mod ids in newest-first priority order for automatic world/registry migration. */
    public static final List<String> LEGACY_IDS = List.of(LEGACY_CREATE_ID, LEGACY_ID);
    public static final String COMMAND = "ms";
    public static final String LEGACY_COMMAND = "cms";
    /** Bumped for incompatible payload or block-state changes. */
    private static final String PROTOCOL = "36";

    public static final MsRegistry<EntityType<?>> ENTITIES = MsRegistry.create(Registries.ENTITY_TYPE, MOD_ID);
    public static final MsRegistry<SoundEvent> SOUNDS = MsRegistry.create(Registries.SOUND_EVENT, MOD_ID);
    public static final MsBlockRegistry BLOCKS = MsBlockRegistry.create(MOD_ID);
    public static final MsItemRegistry ITEMS = MsItemRegistry.create(MOD_ID);
    public static final MsRegistry<BlockEntityType<?>> BLOCK_ENTITIES =
            MsRegistry.create(Registries.BLOCK_ENTITY_TYPE, MOD_ID);
    public static final MsRegistry<CreativeModeTab> TABS = MsRegistry.create(Registries.CREATIVE_MODE_TAB, MOD_ID);
    public static final MsRegistry<MenuType<?>> MENUS = MsRegistry.create(Registries.MENU, MOD_ID);
    public static final MsRegistry<RecipeSerializer<?>> RECIPE_SERIALIZERS =
            MsRegistry.create(Registries.RECIPE_SERIALIZER, MOD_ID);
    //? if >=1.21 {
    public static final MsRegistry<CriterionTrigger<?>> TRIGGERS =
            MsRegistry.create(Registries.TRIGGER_TYPE, MOD_ID);
    //?}

    private MediaSystems() {
    }

    public static void register(List<? extends Feature> features) {
        features.forEach(Feature::register);
        ServerConfig.register();
        // Worlds from create_media_systems (1.x) and disksb (0.x) keep all blocks, items, entities, components, and data.
        MsPlatform.finishRegistration(LEGACY_IDS);
        MsEvents.onServerAboutToStart(MsEvents.Priority.HIGHEST, WorldMigration::onServerAboutToStart);
        MsNetwork.registerPayloads(PROTOCOL, registrar -> {
            ServerConfig.registerPayloads(registrar);
            features.forEach(feature -> feature.registerPayloads(registrar));
        });
    }

    public static ResourceLocation id(String path) {
        return MsCompat.id(MOD_ID, path);
    }

    public static ResourceLocation legacyId(String path) {
        return MsCompat.id(LEGACY_ID, path);
    }

    /** Rewrites a legacy {@code create_media_systems:} or {@code disksb:} resource location to {@code media_systems:}. */
    @Nullable
    public static ResourceLocation normalizeId(@Nullable ResourceLocation id) {
        if (id == null) {
            return null;
        }
        return LEGACY_IDS.contains(id.getNamespace()) ? id(id.getPath()) : id;
    }
}
