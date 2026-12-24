package org.haruyq.mediasystems.pedalboard;

import org.haruyq.mediasystems.platform.PacketCodecs;

import org.haruyq.mediasystems.platform.PacketCodec;

import org.haruyq.mediasystems.platform.MsMath;

import com.mojang.serialization.Codec;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

/** Size classes of pedalboards (each managed by a single root BlockEntity). */
public enum BoardSize implements StringRepresentable {
    SMALL("pedalboard_small", 1, 1, 4, 3.4f, 1.0f),
    MEDIUM("pedalboard_medium", 2, 1, 4, 3.4f, 1.0f),
    LARGE("pedalboard_large", 3, 1, 4, 3.4f, 1.0f),
    XL("pedalboard_xl", 2, 2, 7, 5.2f, 1.0f);

    public static final Codec<BoardSize> CODEC = StringRepresentable.fromEnum(BoardSize::values);
    public static final PacketCodec<ByteBuf, BoardSize> STREAM_CODEC =
            PacketCodecs.idMapper(i -> values()[MsMath.clamp(i, 0, values().length - 1)], Enum::ordinal);

    public final String blockId;
    public final int widthBlocks;
    public final int depthBlocks;
    public final int slatCount;
    /** Top deck height (1/16 blocks) at the back edge on slatted boards. */
    public final float slattedBackY;
    /** Top deck height (1/16 blocks) at the front edge on slatted boards. */
    public final float slattedFrontY;

    BoardSize(String blockId, int widthBlocks, int depthBlocks, int slatCount, float slattedBackY, float slattedFrontY) {
        this.blockId = blockId;
        this.widthBlocks = widthBlocks;
        this.depthBlocks = depthBlocks;
        this.slatCount = slatCount;
        this.slattedBackY = slattedBackY;
        this.slattedFrontY = slattedFrontY;
    }

    public float widthPx() {
        return widthBlocks * 16f;
    }

    public float depthPx() {
        return depthBlocks * 16f;
    }

    @Override
    public String getSerializedName() {
        return blockId;
    }

    /** Visual & structural finish variants of a pedalboard. */
    public enum Finish implements StringRepresentable {
        SLATTED_BLACK("slatted_black", true, 0x1A1C20, 0x22252A, 0x353942, 0x141518, Items.BLACK_DYE),
        SLATTED_SILVER("slatted_silver", true, 0x9CA3AD, 0xB8C0CA, 0xD2D8E0, 0x26282E, Items.IRON_INGOT),
        WOOD_WALNUT("wood_walnut", true, 0x5C3A21, 0x6F472B, 0x8A5D3B, 0x1E1A17, Items.DARK_OAK_PLANKS),
        CASE_BLACK("case_black", false, 0x191A1E, 0x23252A, 0xB8BDC6, 0x1B1D22, Items.LEATHER),
        CASE_TWEED("case_tweed", false, 0xC69E57, 0x9A773A, 0x6B4423, 0x2A2018, Items.WHEAT);

        public static final Codec<Finish> CODEC = StringRepresentable.fromEnum(Finish::values);
        public static final PacketCodec<ByteBuf, Finish> STREAM_CODEC =
                PacketCodecs.idMapper(i -> values()[MsMath.clamp(i, 0, values().length - 1)], Enum::ordinal);

        public final String id;
        public final boolean slatted;
        public final int frameColor;
        public final int railColor;
        public final int trimColor;
        public final int velcroColor;
        public final Item craftMaterial;

        Finish(String id, boolean slatted, int frameColor, int railColor, int trimColor, int velcroColor, Item craftMaterial) {
            this.id = id;
            this.slatted = slatted;
            this.frameColor = frameColor;
            this.railColor = railColor;
            this.trimColor = trimColor;
            this.velcroColor = velcroColor;
            this.craftMaterial = craftMaterial;
        }

        @Override
        public String getSerializedName() {
            return id;
        }

        public Component displayName() {
            return Component.translatable("board_finish.media_systems." + id);
        }

        public static Finish byMaterial(Item item) {
            for (Finish f : values()) {
                if (f.craftMaterial == item) return f;
            }
            return SLATTED_BLACK;
        }

        public static boolean acceptsMaterial(Item item) {
            for (Finish f : values()) {
                if (f.craftMaterial == item) return true;
            }
            return false;
        }
    }
}
