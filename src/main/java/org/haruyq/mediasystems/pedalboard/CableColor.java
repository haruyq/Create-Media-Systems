package org.haruyq.mediasystems.pedalboard;

import org.haruyq.mediasystems.platform.PacketCodecs;

import org.haruyq.mediasystems.platform.PacketCodec;

import org.haruyq.mediasystems.platform.MsMath;

import com.mojang.serialization.Codec;
import io.netty.buffer.ByteBuf;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.DyeItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

/** Cable jacket color variants for shield and patch cables (plus DC black). */
public enum CableColor implements StringRepresentable {
    BLACK("black", 0x282B33, 0x353944, Items.BLACK_DYE),
    TWEED("tweed", 0xC69D52, 0x8C692B, Items.WHEAT),
    RED("red", 0xB82B28, 0x871F1D, Items.RED_DYE),
    BLUE("blue", 0x2A5EA8, 0x1E447A, Items.BLUE_DYE),
    YELLOW("yellow", 0xD8AD2C, 0xA8841E, Items.YELLOW_DYE),
    WHITE("white", 0xDFDED6, 0xB8B7AE, Items.WHITE_DYE),
    GREEN("green", 0x2D8A4E, 0x1F6337, Items.GREEN_DYE),
    ORANGE("orange", 0xD96B27, 0xA84F19, Items.ORANGE_DYE),
    PURPLE("purple", 0x763BA6, 0x55297A, Items.PURPLE_DYE);

    public static final Codec<CableColor> CODEC = StringRepresentable.fromEnum(CableColor::values);
    public static final PacketCodec<ByteBuf, CableColor> STREAM_CODEC =
            PacketCodecs.idMapper(i -> values()[MsMath.clamp(i, 0, values().length - 1)], Enum::ordinal);

    public final String id;
    public final int color;
    public final int stripeColor;
    public final Item dyeMaterial;

    CableColor(String id, int color, int stripeColor, Item dyeMaterial) {
        this.id = id;
        this.color = color;
        this.stripeColor = stripeColor;
        this.dyeMaterial = dyeMaterial;
    }

    @Override
    public String getSerializedName() {
        return id;
    }

    public Component displayName() {
        return Component.translatable("cable_color.media_systems." + id);
    }

    public static CableColor byId(String id) {
        for (CableColor c : values()) {
            if (c.id.equals(id)) return c;
        }
        return BLACK;
    }

    public void saveNbt(CompoundTag tag, String key) {
        tag.putString(key, id);
    }

    /** Loads a cable color by serialized name, falling back to legacy integer ordinal for older world saves. */
    public static CableColor loadNbt(CompoundTag tag, String key) {
        if (tag.contains(key, Tag.TAG_STRING)) {
            return byId(tag.getString(key));
        }
        if (tag.contains(key, Tag.TAG_ANY_NUMERIC)) {
            return values()[MsMath.clamp(tag.getInt(key), 0, values().length - 1)];
        }
        return BLACK;
    }

    public static CableColor byMaterial(Item item) {
        for (CableColor c : values()) {
            if (c.dyeMaterial == item) return c;
        }
        if (item instanceof DyeItem dye) {
            return switch (dye.getDyeColor()) {
                case RED, PINK -> RED;
                case BLUE, LIGHT_BLUE, CYAN -> BLUE;
                case YELLOW -> YELLOW;
                case WHITE, LIGHT_GRAY -> WHITE;
                case GREEN, LIME -> GREEN;
                case ORANGE -> ORANGE;
                case PURPLE, MAGENTA -> PURPLE;
                case BROWN -> TWEED;
                default -> BLACK;
            };
        }
        return BLACK;
    }

    public static boolean acceptsMaterial(Item item) {
        for (CableColor c : values()) {
            if (c.dyeMaterial == item) return true;
        }
        return item instanceof DyeItem;
    }
}
