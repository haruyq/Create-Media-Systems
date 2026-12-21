package org.haruyq.createmediasystems.pedalboard;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.StringRepresentable;

/**
 * Full serializable snapshot of a pedalboard's finish, mounted pedals (with exact positions/angles/knobs),
 * and internal patch & DC cables (with waypoints & under-board flags).
 * Used both for BlockEntity persistence/sync and for whole-board item carrying!
 */
public record PedalboardContents(BoardSize.Finish finish, List<MountedPedal> pedals, List<BoardCable> cables) {
    public static final PedalboardContents EMPTY = new PedalboardContents(BoardSize.Finish.SLATTED_BLACK, List.of(), List.of());

    public enum MountLayer implements StringRepresentable {
        TOP("top"),
        UNDER("under"),
        ON_RISER("on_riser");

        public static final Codec<MountLayer> CODEC = StringRepresentable.fromEnum(MountLayer::values);
        public static final StreamCodec<ByteBuf, MountLayer> STREAM_CODEC =
                ByteBufCodecs.idMapper(i -> values()[Math.clamp(i, 0, values().length - 1)], Enum::ordinal);
        private final String id;

        MountLayer(String id) {
            this.id = id;
        }

        @Override
        public String getSerializedName() {
            return id;
        }
    }

    public enum CableKind implements StringRepresentable {
        PATCH("patch"),
        DC("dc");

        public static final Codec<CableKind> CODEC = StringRepresentable.fromEnum(CableKind::values);
        public static final StreamCodec<ByteBuf, CableKind> STREAM_CODEC =
                ByteBufCodecs.idMapper(i -> values()[Math.clamp(i, 0, values().length - 1)], Enum::ordinal);
        private final String id;

        CableKind(String id) {
            this.id = id;
        }

        @Override
        public String getSerializedName() {
            return id;
        }
    }

    public record MountedPedal(int unitId, float u, float v, float yawDeg, MountLayer layer, int riserUnitId, PedalState state) {
        public static final Codec<MountedPedal> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.INT.fieldOf("unit").forGetter(MountedPedal::unitId),
                Codec.FLOAT.fieldOf("u").forGetter(MountedPedal::u),
                Codec.FLOAT.fieldOf("v").forGetter(MountedPedal::v),
                Codec.FLOAT.optionalFieldOf("yaw", 0f).forGetter(MountedPedal::yawDeg),
                MountLayer.CODEC.optionalFieldOf("layer", MountLayer.TOP).forGetter(MountedPedal::layer),
                Codec.INT.optionalFieldOf("riser", -1).forGetter(MountedPedal::riserUnitId),
                PedalState.CODEC.fieldOf("state").forGetter(MountedPedal::state)
        ).apply(i, MountedPedal::new));

        public static final StreamCodec<ByteBuf, MountedPedal> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> {
                    ByteBufCodecs.VAR_INT.encode(buf, p.unitId);
                    buf.writeFloat(p.u);
                    buf.writeFloat(p.v);
                    buf.writeFloat(p.yawDeg);
                    MountLayer.STREAM_CODEC.encode(buf, p.layer);
                    ByteBufCodecs.VAR_INT.encode(buf, p.riserUnitId);
                    PedalState.STREAM_CODEC.encode(buf, p.state);
                },
                buf -> new MountedPedal(
                        ByteBufCodecs.VAR_INT.decode(buf),
                        buf.readFloat(),
                        buf.readFloat(),
                        buf.readFloat(),
                        MountLayer.STREAM_CODEC.decode(buf),
                        ByteBufCodecs.VAR_INT.decode(buf),
                        PedalState.STREAM_CODEC.decode(buf)));

        public MountedPedal withState(PedalState next) {
            return new MountedPedal(unitId, u, v, yawDeg, layer, riserUnitId, next);
        }

        public CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            tag.putInt("Unit", unitId);
            tag.putFloat("U", u);
            tag.putFloat("V", v);
            tag.putFloat("Yaw", yawDeg);
            tag.putInt("Layer", layer.ordinal());
            tag.putInt("Riser", riserUnitId);
            tag.put("State", state.save());
            return tag;
        }

        public static MountedPedal load(CompoundTag tag) {
            int unitId = tag.getInt("Unit");
            float u = tag.getFloat("U");
            float v = tag.getFloat("V");
            float yaw = tag.getFloat("Yaw");
            int layerIdx = Math.clamp(tag.getInt("Layer"), 0, MountLayer.values().length - 1);
            int riser = tag.contains("Riser") ? tag.getInt("Riser") : -1;
            PedalState state = PedalState.load(tag.getCompound("State"), PedalRegistry.METAL_ZONE_ID);
            return new MountedPedal(unitId, u, v, yaw, MountLayer.values()[layerIdx], riser, state);
        }
    }

    public record Waypoint(float u, float v, boolean underBoard) {
        public static final Codec<Waypoint> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.FLOAT.fieldOf("u").forGetter(Waypoint::u),
                Codec.FLOAT.fieldOf("v").forGetter(Waypoint::v),
                Codec.BOOL.optionalFieldOf("under", false).forGetter(Waypoint::underBoard)
        ).apply(i, Waypoint::new));

        public static final StreamCodec<ByteBuf, Waypoint> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.FLOAT, Waypoint::u,
                ByteBufCodecs.FLOAT, Waypoint::v,
                ByteBufCodecs.BOOL, Waypoint::underBoard,
                Waypoint::new);

        public CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            tag.putFloat("U", u);
            tag.putFloat("V", v);
            tag.putBoolean("Under", underBoard);
            return tag;
        }

        public static Waypoint load(CompoundTag tag) {
            return new Waypoint(tag.getFloat("U"), tag.getFloat("V"), tag.getBoolean("Under"));
        }
    }

    public record BoardCable(int id, CableKind kind, CableColor color,
                             int fromUnit, String fromJack, int toUnit, String toJack,
                             List<Waypoint> waypoints) {
        public static final Codec<BoardCable> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.INT.fieldOf("id").forGetter(BoardCable::id),
                CableKind.CODEC.fieldOf("kind").forGetter(BoardCable::kind),
                CableColor.CODEC.optionalFieldOf("color", CableColor.BLACK).forGetter(BoardCable::color),
                Codec.INT.fieldOf("from_unit").forGetter(BoardCable::fromUnit),
                Codec.STRING.fieldOf("from_jack").forGetter(BoardCable::fromJack),
                Codec.INT.fieldOf("to_unit").forGetter(BoardCable::toUnit),
                Codec.STRING.fieldOf("to_jack").forGetter(BoardCable::toJack),
                Waypoint.CODEC.listOf().optionalFieldOf("waypoints", List.of()).forGetter(BoardCable::waypoints)
        ).apply(i, BoardCable::new));

        public static final StreamCodec<ByteBuf, BoardCable> STREAM_CODEC = StreamCodec.of(
                (buf, c) -> {
                    ByteBufCodecs.VAR_INT.encode(buf, c.id);
                    CableKind.STREAM_CODEC.encode(buf, c.kind);
                    CableColor.STREAM_CODEC.encode(buf, c.color);
                    ByteBufCodecs.VAR_INT.encode(buf, c.fromUnit);
                    ByteBufCodecs.STRING_UTF8.encode(buf, c.fromJack);
                    ByteBufCodecs.VAR_INT.encode(buf, c.toUnit);
                    ByteBufCodecs.STRING_UTF8.encode(buf, c.toJack);
                    Waypoint.STREAM_CODEC.apply(ByteBufCodecs.list(16)).encode(buf, c.waypoints);
                },
                buf -> new BoardCable(
                        ByteBufCodecs.VAR_INT.decode(buf),
                        CableKind.STREAM_CODEC.decode(buf),
                        CableColor.STREAM_CODEC.decode(buf),
                        ByteBufCodecs.VAR_INT.decode(buf),
                        ByteBufCodecs.STRING_UTF8.decode(buf),
                        ByteBufCodecs.VAR_INT.decode(buf),
                        ByteBufCodecs.STRING_UTF8.decode(buf),
                        Waypoint.STREAM_CODEC.apply(ByteBufCodecs.list(16)).decode(buf)));

        public BoardCable {
            waypoints = List.copyOf(waypoints);
        }

        public boolean touches(int unitId, String jackName) {
            return (fromUnit == unitId && fromJack.equals(jackName)) || (toUnit == unitId && toJack.equals(jackName));
        }

        public boolean touchesUnit(int unitId) {
            return fromUnit == unitId || toUnit == unitId;
        }

        public CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            tag.putInt("Id", id);
            tag.putInt("Kind", kind.ordinal());
            tag.putInt("Color", color.ordinal());
            tag.putInt("FromUnit", fromUnit);
            tag.putString("FromJack", fromJack);
            tag.putInt("ToUnit", toUnit);
            tag.putString("ToJack", toJack);
            ListTag wps = new ListTag();
            for (Waypoint wp : waypoints) wps.add(wp.save());
            tag.put("Waypoints", wps);
            return tag;
        }

        public static BoardCable load(CompoundTag tag) {
            int kindIdx = Math.clamp(tag.getInt("Kind"), 0, CableKind.values().length - 1);
            int colorIdx = Math.clamp(tag.getInt("Color"), 0, CableColor.values().length - 1);
            List<Waypoint> wps = new ArrayList<>();
            for (Tag raw : tag.getList("Waypoints", Tag.TAG_COMPOUND)) {
                wps.add(Waypoint.load((CompoundTag) raw));
            }
            return new BoardCable(
                    tag.getInt("Id"),
                    CableKind.values()[kindIdx],
                    CableColor.values()[colorIdx],
                    tag.getInt("FromUnit"),
                    tag.getString("FromJack"),
                    tag.getInt("ToUnit"),
                    tag.getString("ToJack"),
                    wps);
        }
    }

    public static final Codec<PedalboardContents> CODEC = RecordCodecBuilder.create(i -> i.group(
            BoardSize.Finish.CODEC.optionalFieldOf("finish", BoardSize.Finish.SLATTED_BLACK).forGetter(PedalboardContents::finish),
            MountedPedal.CODEC.listOf().optionalFieldOf("pedals", List.of()).forGetter(PedalboardContents::pedals),
            BoardCable.CODEC.listOf().optionalFieldOf("cables", List.of()).forGetter(PedalboardContents::cables)
    ).apply(i, PedalboardContents::new));

    public static final StreamCodec<ByteBuf, PedalboardContents> STREAM_CODEC = StreamCodec.composite(
            BoardSize.Finish.STREAM_CODEC, PedalboardContents::finish,
            MountedPedal.STREAM_CODEC.apply(ByteBufCodecs.list(64)), PedalboardContents::pedals,
            BoardCable.STREAM_CODEC.apply(ByteBufCodecs.list(128)), PedalboardContents::cables,
            PedalboardContents::new);

    public PedalboardContents {
        pedals = List.copyOf(pedals);
        cables = List.copyOf(cables);
    }

    public PedalboardContents withFinish(BoardSize.Finish next) {
        return new PedalboardContents(next, pedals, cables);
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putString("Finish", finish.getSerializedName());
        ListTag pedalList = new ListTag();
        for (MountedPedal p : pedals) pedalList.add(p.save());
        tag.put("Pedals", pedalList);
        ListTag cableList = new ListTag();
        for (BoardCable c : cables) cableList.add(c.save());
        tag.put("Cables", cableList);
        return tag;
    }

    public static PedalboardContents load(CompoundTag tag) {
        BoardSize.Finish finish = BoardSize.Finish.SLATTED_BLACK;
        if (tag.contains("Finish", Tag.TAG_STRING)) {
            String raw = tag.getString("Finish");
            for (BoardSize.Finish f : BoardSize.Finish.values()) {
                if (f.getSerializedName().equals(raw)) {
                    finish = f;
                    break;
                }
            }
        }
        List<MountedPedal> pedals = new ArrayList<>();
        for (Tag raw : tag.getList("Pedals", Tag.TAG_COMPOUND)) {
            pedals.add(MountedPedal.load((CompoundTag) raw));
        }
        List<BoardCable> cables = new ArrayList<>();
        for (Tag raw : tag.getList("Cables", Tag.TAG_COMPOUND)) {
            cables.add(BoardCable.load((CompoundTag) raw));
        }
        return new PedalboardContents(finish, pedals, cables);
    }
}
