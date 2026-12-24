package org.haruyq.mediasystems.platform;

import org.jetbrains.annotations.Nullable;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
//? if >=1.21 {
import net.minecraft.core.component.DataComponents;
//?} else {
/*import net.minecraft.world.item.RecordItem;*/
//?}

/**
 * Lightweight version-compat helpers bridging MC 1.21.1 and MC 1.20.1 vanilla API differences cleanly
 * without scattering preprocessor blocks across feature classes.
 */
public final class MsCompat {
    private MsCompat() {
    }

    public static ResourceLocation id(String namespace, String path) {
        //? if >=1.21 {
        return ResourceLocation.fromNamespaceAndPath(namespace, path);
        //?} else {
        /*return new ResourceLocation(namespace, path);*/
        //?}
    }

    public static ResourceLocation parseId(String location) {
        //? if >=1.21 {
        return ResourceLocation.parse(location);
        //?} else {
        /*return new ResourceLocation(location);*/
        //?}
    }

    public static ResourceLocation vanillaId(String path) {
        //? if >=1.21 {
        return ResourceLocation.withDefaultNamespace(path);
        //?} else {
        /*return new ResourceLocation("minecraft", path);*/
        //?}
    }

    public static boolean isCreative(@Nullable Player player) {
        if (player == null) {
            return false;
        }
        //? if >=1.21 {
        return player.hasInfiniteMaterials();
        //?} else {
        /*return player.getAbilities().instabuild;*/
        //?}
    }

    public static void consume(ItemStack stack, int amount, @Nullable Player player) {
        //? if >=1.21 {
        stack.consume(amount, player);
        //?} else {
        /*if (!isCreative(player)) {
            stack.shrink(amount);
        }*/
        //?}
    }

    public static boolean isMusicDisc(ItemStack stack) {
        //? if >=1.21 {
        return stack.has(DataComponents.JUKEBOX_PLAYABLE);
        //?} else {
        /*return stack.getItem() instanceof RecordItem;*/
        //?}
    }

    public static java.util.Optional<net.minecraft.core.BlockPos> readBlockPos(
            net.minecraft.nbt.CompoundTag tag, String key) {
        //? if >=1.21 {
        return net.minecraft.nbt.NbtUtils.readBlockPos(tag, key);
        //?} else {
        /*if (!tag.contains(key, net.minecraft.nbt.Tag.TAG_COMPOUND)) {
            return java.util.Optional.empty();
        }
        return java.util.Optional.of(net.minecraft.nbt.NbtUtils.readBlockPos(tag.getCompound(key)));*/
        //?}
    }

    public static net.minecraft.nbt.Tag saveItem(ItemStack stack, net.minecraft.core.HolderLookup.Provider registries) {
        //? if >=1.21 {
        return stack.save(registries);
        //?} else {
        /*return stack.save(new net.minecraft.nbt.CompoundTag());*/
        //?}
    }

    public static ItemStack loadItem(net.minecraft.nbt.CompoundTag tag,
                                     net.minecraft.core.HolderLookup.Provider registries) {
        //? if >=1.21 {
        return ItemStack.parseOptional(registries, tag);
        //?} else {
        /*return ItemStack.of(tag);*/
        //?}
    }

    public static net.minecraft.network.chat.MutableComponent withColor(
            net.minecraft.network.chat.MutableComponent component, int rgb) {
        return component.withStyle(style -> style.withColor(rgb));
    }

    public static double blockInteractionRange(Player player) {
        //? if >=1.21 {
        return player.blockInteractionRange();
        //?} else {
        /*return 4.5;*/
        //?}
    }

    public static boolean canInteractWithBlock(Player player, net.minecraft.core.BlockPos pos, double margin) {
        //? if >=1.21 {
        return player.canInteractWithBlock(pos, margin);
        //?} else {
        /*double limit = 4.5 + margin;
        return player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= limit * limit;*/
        //?}
    }

    public static int requestedViewDistance(net.minecraft.server.level.ServerPlayer player) {
        //? if >=1.21 {
        return player.requestedViewDistance();
        //?} else {
        /*return player.server.getPlayerList().getViewDistance();*/
        //?}
    }

    public static void hurtAndBreak(ItemStack stack, int amount,
                                    net.minecraft.world.entity.LivingEntity entity,
                                    net.minecraft.world.entity.EquipmentSlot slot) {
        //? if >=1.21 {
        stack.hurtAndBreak(amount, entity, slot);
        //?} else {
        /*stack.hurtAndBreak(amount, entity, e -> e.broadcastBreakEvent(slot));*/
        //?}
    }

    public static <T> T getOrThrow(com.mojang.serialization.DataResult<T> result) {
        //? if >=1.21 {
        return result.getOrThrow();
        //?} else {
        /*return result.getOrThrow(false, s -> {});*/
        //?}
    }

    public static void closeJnaMemory(@Nullable com.sun.jna.Memory memory) {
        if (memory == null) {
            return;
        }
        //? if >=1.21 {
        memory.close();
        //?} else {
        /*// JNA 5.12 (MC 1.20.1) releases Memory automatically via its Cleaner/finalizer.*/
        //?}
    }

    public static int hashItemStack(ItemStack stack) {
        if (stack.isEmpty()) {
            return 0;
        }
        //? if >=1.21 {
        return ItemStack.hashItemAndComponents(stack);
        //?} else {
        /*return java.util.Objects.hash(stack.getItem(), stack.getTag());*/
        //?}
    }

    public static int dyeColorRgb(net.minecraft.world.item.DyeColor color) {
        //? if >=1.21 {
        return color.getTextureDiffuseColor() & 0xFFFFFF;
        //?} else {
        /*float[] c = color.getTextureDiffuseColors();
        return ((Math.round(c[0] * 255) & 0xFF) << 16)
                | ((Math.round(c[1] * 255) & 0xFF) << 8)
                | (Math.round(c[2] * 255) & 0xFF);*/
        //?}
    }

    public static net.minecraft.world.level.ClipContext clipContext(
            net.minecraft.world.phys.Vec3 from, net.minecraft.world.phys.Vec3 to,
            net.minecraft.world.level.ClipContext.Block block,
            net.minecraft.world.level.ClipContext.Fluid fluid) {
        //? if >=1.21 {
        return new net.minecraft.world.level.ClipContext(from, to, block, fluid,
                net.minecraft.world.phys.shapes.CollisionContext.empty());
        //?} else {
        /*return new net.minecraft.world.level.ClipContext(from, to, block, fluid, null);*/
        //?}
    }

    public static <T> com.mojang.serialization.Codec<java.util.List<T>> boundedListCodec(
            com.mojang.serialization.Codec<T> element, int min, int max) {
        //? if >=1.21 {
        return element.listOf(min, max);
        //?} else {
        /*return element.listOf();*/
        //?}
    }

    public static net.minecraft.world.phys.AABB encapsulatingFullBlocks(
            net.minecraft.core.BlockPos a, net.minecraft.core.BlockPos b) {
        return new net.minecraft.world.phys.AABB(
                Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()), Math.min(a.getZ(), b.getZ()),
                Math.max(a.getX(), b.getX()) + 1.0, Math.max(a.getY(), b.getY()) + 1.0, Math.max(a.getZ(), b.getZ()) + 1.0);
    }
}
