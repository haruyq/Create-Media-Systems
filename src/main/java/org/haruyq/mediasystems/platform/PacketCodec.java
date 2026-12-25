package org.haruyq.mediasystems.platform;

import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Function;

import io.netty.buffer.ByteBuf;
//? if >=1.21 {
import net.minecraft.network.codec.StreamCodec;
//?}

/**
 * Version- and loader-neutral binary codec mirroring MC 1.21's {@link StreamCodec} (including 7-12 field
 * {@code composite} overloads replacing {@code NeoForgeStreamCodecs.composite}).
 * Compiles identically on MC 1.20.1 (where vanilla {@code StreamCodec} does not exist) and wraps into
 * {@link StreamCodec} with zero overhead on MC 1.21.1.
 */
public interface PacketCodec<B, V> {
    V decode(B buf);

    void encode(B buf, V value);

    default <O> PacketCodec<B, O> map(Function<? super V, ? extends O> to, Function<? super O, ? extends V> from) {
        PacketCodec<B, V> self = this;
        return new PacketCodec<>() {
            @Override
            public O decode(B buf) {
                return to.apply(self.decode(buf));
            }

            @Override
            public void encode(B buf, O value) {
                self.encode(buf, from.apply(value));
            }
        };
    }

    default <O> PacketCodec<B, O> dispatch(Function<? super O, ? extends V> type,
                                           Function<? super V, ? extends PacketCodec<? super B, ? extends O>> codec) {
        PacketCodec<B, V> self = this;
        return new PacketCodec<>() {
            @Override
            public O decode(B buf) {
                V key = self.decode(buf);
                return codec.apply(key).decode(buf);
            }

            @SuppressWarnings("unchecked")
            @Override
            public void encode(B buf, O value) {
                V key = type.apply(value);
                self.encode(buf, key);
                PacketCodec<B, O> sub = (PacketCodec<B, O>) codec.apply(key);
                sub.encode(buf, value);
            }
        };
    }

    default <O> PacketCodec<B, O> apply(UnaryOp<B, V, O> op) {
        return op.apply(this);
    }

    //? if >=1.21 {
    /** Adapts this codec to a MC 1.21 vanilla {@link StreamCodec}. */
    default StreamCodec<B, V> toStreamCodec() {
        return StreamCodec.of(this::encode, this::decode);
    }

    static <B, V> PacketCodec<B, V> fromStreamCodec(StreamCodec<B, V> codec) {
        return of(codec::encode, codec::decode);
    }
    //?}

    @FunctionalInterface
    interface UnaryOp<B, V, O> {
        PacketCodec<B, O> apply(PacketCodec<B, V> codec);
    }

    static <B, V> PacketCodec<B, V> of(BiConsumer<B, V> encoder, Function<B, V> decoder) {
        return new PacketCodec<>() {
            @Override
            public V decode(B buf) {
                return decoder.apply(buf);
            }

            @Override
            public void encode(B buf, V value) {
                encoder.accept(buf, value);
            }
        };
    }

    static <B, V> PacketCodec<B, V> ofMember(BiConsumer<V, B> encoder, Function<B, V> decoder) {
        return of((buf, value) -> encoder.accept(value, buf), decoder);
    }

    static <B, V> PacketCodec<B, V> unit(V value) {
        return new PacketCodec<>() {
            @Override
            public V decode(B buf) {
                return value;
            }

            @Override
            public void encode(B buf, V v) {
                if (!value.equals(v)) {
                    throw new IllegalStateException("Can't encode '" + v + "', expected '" + value + "'");
                }
            }
        };
    }

    // --- composite overloads (1 to 12 fields) ---

    static <B, C, T1> PacketCodec<B, C> composite(
            PacketCodec<? super B, T1> c1, Function<C, T1> g1,
            Function<T1, C> ctor) {
        return new PacketCodec<>() {
            @Override public C decode(B b) { return ctor.apply(c1.decode(b)); }
            @Override public void encode(B b, C v) { c1.encode(b, g1.apply(v)); }
        };
    }

    static <B, C, T1, T2> PacketCodec<B, C> composite(
            PacketCodec<? super B, T1> c1, Function<C, T1> g1,
            PacketCodec<? super B, T2> c2, Function<C, T2> g2,
            BiFunction<T1, T2, C> ctor) {
        return new PacketCodec<>() {
            @Override public C decode(B b) { return ctor.apply(c1.decode(b), c2.decode(b)); }
            @Override public void encode(B b, C v) { c1.encode(b, g1.apply(v)); c2.encode(b, g2.apply(v)); }
        };
    }

    @FunctionalInterface interface Fn3<T1, T2, T3, R> { R apply(T1 a, T2 b, T3 c); }
    static <B, C, T1, T2, T3> PacketCodec<B, C> composite(
            PacketCodec<? super B, T1> c1, Function<C, T1> g1,
            PacketCodec<? super B, T2> c2, Function<C, T2> g2,
            PacketCodec<? super B, T3> c3, Function<C, T3> g3,
            Fn3<T1, T2, T3, C> ctor) {
        return new PacketCodec<>() {
            @Override public C decode(B b) { return ctor.apply(c1.decode(b), c2.decode(b), c3.decode(b)); }
            @Override public void encode(B b, C v) {
                c1.encode(b, g1.apply(v)); c2.encode(b, g2.apply(v)); c3.encode(b, g3.apply(v));
            }
        };
    }

    @FunctionalInterface interface Fn4<T1, T2, T3, T4, R> { R apply(T1 a, T2 b, T3 c, T4 d); }
    static <B, C, T1, T2, T3, T4> PacketCodec<B, C> composite(
            PacketCodec<? super B, T1> c1, Function<C, T1> g1,
            PacketCodec<? super B, T2> c2, Function<C, T2> g2,
            PacketCodec<? super B, T3> c3, Function<C, T3> g3,
            PacketCodec<? super B, T4> c4, Function<C, T4> g4,
            Fn4<T1, T2, T3, T4, C> ctor) {
        return new PacketCodec<>() {
            @Override public C decode(B b) { return ctor.apply(c1.decode(b), c2.decode(b), c3.decode(b), c4.decode(b)); }
            @Override public void encode(B b, C v) {
                c1.encode(b, g1.apply(v)); c2.encode(b, g2.apply(v)); c3.encode(b, g3.apply(v)); c4.encode(b, g4.apply(v));
            }
        };
    }

    @FunctionalInterface interface Fn5<T1, T2, T3, T4, T5, R> { R apply(T1 a, T2 b, T3 c, T4 d, T5 e); }
    static <B, C, T1, T2, T3, T4, T5> PacketCodec<B, C> composite(
            PacketCodec<? super B, T1> c1, Function<C, T1> g1,
            PacketCodec<? super B, T2> c2, Function<C, T2> g2,
            PacketCodec<? super B, T3> c3, Function<C, T3> g3,
            PacketCodec<? super B, T4> c4, Function<C, T4> g4,
            PacketCodec<? super B, T5> c5, Function<C, T5> g5,
            Fn5<T1, T2, T3, T4, T5, C> ctor) {
        return new PacketCodec<>() {
            @Override public C decode(B b) {
                return ctor.apply(c1.decode(b), c2.decode(b), c3.decode(b), c4.decode(b), c5.decode(b));
            }
            @Override public void encode(B b, C v) {
                c1.encode(b, g1.apply(v)); c2.encode(b, g2.apply(v)); c3.encode(b, g3.apply(v));
                c4.encode(b, g4.apply(v)); c5.encode(b, g5.apply(v));
            }
        };
    }

    @FunctionalInterface interface Fn6<T1, T2, T3, T4, T5, T6, R> { R apply(T1 a, T2 b, T3 c, T4 d, T5 e, T6 f); }
    static <B, C, T1, T2, T3, T4, T5, T6> PacketCodec<B, C> composite(
            PacketCodec<? super B, T1> c1, Function<C, T1> g1,
            PacketCodec<? super B, T2> c2, Function<C, T2> g2,
            PacketCodec<? super B, T3> c3, Function<C, T3> g3,
            PacketCodec<? super B, T4> c4, Function<C, T4> g4,
            PacketCodec<? super B, T5> c5, Function<C, T5> g5,
            PacketCodec<? super B, T6> c6, Function<C, T6> g6,
            Fn6<T1, T2, T3, T4, T5, T6, C> ctor) {
        return new PacketCodec<>() {
            @Override public C decode(B b) {
                return ctor.apply(c1.decode(b), c2.decode(b), c3.decode(b), c4.decode(b), c5.decode(b), c6.decode(b));
            }
            @Override public void encode(B b, C v) {
                c1.encode(b, g1.apply(v)); c2.encode(b, g2.apply(v)); c3.encode(b, g3.apply(v));
                c4.encode(b, g4.apply(v)); c5.encode(b, g5.apply(v)); c6.encode(b, g6.apply(v));
            }
        };
    }

    @FunctionalInterface interface Fn7<T1, T2, T3, T4, T5, T6, T7, R> {
        R apply(T1 a, T2 b, T3 c, T4 d, T5 e, T6 f, T7 g);
    }
    static <B, C, T1, T2, T3, T4, T5, T6, T7> PacketCodec<B, C> composite(
            PacketCodec<? super B, T1> c1, Function<C, T1> g1,
            PacketCodec<? super B, T2> c2, Function<C, T2> g2,
            PacketCodec<? super B, T3> c3, Function<C, T3> g3,
            PacketCodec<? super B, T4> c4, Function<C, T4> g4,
            PacketCodec<? super B, T5> c5, Function<C, T5> g5,
            PacketCodec<? super B, T6> c6, Function<C, T6> g6,
            PacketCodec<? super B, T7> c7, Function<C, T7> g7,
            Fn7<T1, T2, T3, T4, T5, T6, T7, C> ctor) {
        return new PacketCodec<>() {
            @Override public C decode(B b) {
                return ctor.apply(c1.decode(b), c2.decode(b), c3.decode(b), c4.decode(b), c5.decode(b), c6.decode(b), c7.decode(b));
            }
            @Override public void encode(B b, C v) {
                c1.encode(b, g1.apply(v)); c2.encode(b, g2.apply(v)); c3.encode(b, g3.apply(v));
                c4.encode(b, g4.apply(v)); c5.encode(b, g5.apply(v)); c6.encode(b, g6.apply(v));
                c7.encode(b, g7.apply(v));
            }
        };
    }

    @FunctionalInterface interface Fn8<T1, T2, T3, T4, T5, T6, T7, T8, R> {
        R apply(T1 a, T2 b, T3 c, T4 d, T5 e, T6 f, T7 g, T8 h);
    }
    static <B, C, T1, T2, T3, T4, T5, T6, T7, T8> PacketCodec<B, C> composite(
            PacketCodec<? super B, T1> c1, Function<C, T1> g1,
            PacketCodec<? super B, T2> c2, Function<C, T2> g2,
            PacketCodec<? super B, T3> c3, Function<C, T3> g3,
            PacketCodec<? super B, T4> c4, Function<C, T4> g4,
            PacketCodec<? super B, T5> c5, Function<C, T5> g5,
            PacketCodec<? super B, T6> c6, Function<C, T6> g6,
            PacketCodec<? super B, T7> c7, Function<C, T7> g7,
            PacketCodec<? super B, T8> c8, Function<C, T8> g8,
            Fn8<T1, T2, T3, T4, T5, T6, T7, T8, C> ctor) {
        return new PacketCodec<>() {
            @Override public C decode(B b) {
                return ctor.apply(c1.decode(b), c2.decode(b), c3.decode(b), c4.decode(b),
                        c5.decode(b), c6.decode(b), c7.decode(b), c8.decode(b));
            }
            @Override public void encode(B b, C v) {
                c1.encode(b, g1.apply(v)); c2.encode(b, g2.apply(v)); c3.encode(b, g3.apply(v)); c4.encode(b, g4.apply(v));
                c5.encode(b, g5.apply(v)); c6.encode(b, g6.apply(v)); c7.encode(b, g7.apply(v)); c8.encode(b, g8.apply(v));
            }
        };
    }

    @FunctionalInterface interface Fn9<T1, T2, T3, T4, T5, T6, T7, T8, T9, R> {
        R apply(T1 a, T2 b, T3 c, T4 d, T5 e, T6 f, T7 g, T8 h, T9 i);
    }
    static <B, C, T1, T2, T3, T4, T5, T6, T7, T8, T9> PacketCodec<B, C> composite(
            PacketCodec<? super B, T1> c1, Function<C, T1> g1,
            PacketCodec<? super B, T2> c2, Function<C, T2> g2,
            PacketCodec<? super B, T3> c3, Function<C, T3> g3,
            PacketCodec<? super B, T4> c4, Function<C, T4> g4,
            PacketCodec<? super B, T5> c5, Function<C, T5> g5,
            PacketCodec<? super B, T6> c6, Function<C, T6> g6,
            PacketCodec<? super B, T7> c7, Function<C, T7> g7,
            PacketCodec<? super B, T8> c8, Function<C, T8> g8,
            PacketCodec<? super B, T9> c9, Function<C, T9> g9,
            Fn9<T1, T2, T3, T4, T5, T6, T7, T8, T9, C> ctor) {
        return new PacketCodec<>() {
            @Override public C decode(B b) {
                return ctor.apply(c1.decode(b), c2.decode(b), c3.decode(b), c4.decode(b),
                        c5.decode(b), c6.decode(b), c7.decode(b), c8.decode(b), c9.decode(b));
            }
            @Override public void encode(B b, C v) {
                c1.encode(b, g1.apply(v)); c2.encode(b, g2.apply(v)); c3.encode(b, g3.apply(v)); c4.encode(b, g4.apply(v));
                c5.encode(b, g5.apply(v)); c6.encode(b, g6.apply(v)); c7.encode(b, g7.apply(v)); c8.encode(b, g8.apply(v));
                c9.encode(b, g9.apply(v));
            }
        };
    }

    @FunctionalInterface interface Fn10<T1, T2, T3, T4, T5, T6, T7, T8, T9, T10, R> {
        R apply(T1 a, T2 b, T3 c, T4 d, T5 e, T6 f, T7 g, T8 h, T9 i, T10 j);
    }
    static <B, C, T1, T2, T3, T4, T5, T6, T7, T8, T9, T10> PacketCodec<B, C> composite(
            PacketCodec<? super B, T1> c1, Function<C, T1> g1,
            PacketCodec<? super B, T2> c2, Function<C, T2> g2,
            PacketCodec<? super B, T3> c3, Function<C, T3> g3,
            PacketCodec<? super B, T4> c4, Function<C, T4> g4,
            PacketCodec<? super B, T5> c5, Function<C, T5> g5,
            PacketCodec<? super B, T6> c6, Function<C, T6> g6,
            PacketCodec<? super B, T7> c7, Function<C, T7> g7,
            PacketCodec<? super B, T8> c8, Function<C, T8> g8,
            PacketCodec<? super B, T9> c9, Function<C, T9> g9,
            PacketCodec<? super B, T10> c10, Function<C, T10> g10,
            Fn10<T1, T2, T3, T4, T5, T6, T7, T8, T9, T10, C> ctor) {
        return new PacketCodec<>() {
            @Override public C decode(B b) {
                return ctor.apply(c1.decode(b), c2.decode(b), c3.decode(b), c4.decode(b), c5.decode(b),
                        c6.decode(b), c7.decode(b), c8.decode(b), c9.decode(b), c10.decode(b));
            }
            @Override public void encode(B b, C v) {
                c1.encode(b, g1.apply(v)); c2.encode(b, g2.apply(v)); c3.encode(b, g3.apply(v)); c4.encode(b, g4.apply(v));
                c5.encode(b, g5.apply(v)); c6.encode(b, g6.apply(v)); c7.encode(b, g7.apply(v)); c8.encode(b, g8.apply(v));
                c9.encode(b, g9.apply(v)); c10.encode(b, g10.apply(v));
            }
        };
    }

    @FunctionalInterface interface Fn11<T1, T2, T3, T4, T5, T6, T7, T8, T9, T10, T11, R> {
        R apply(T1 a, T2 b, T3 c, T4 d, T5 e, T6 f, T7 g, T8 h, T9 i, T10 j, T11 k);
    }
    static <B, C, T1, T2, T3, T4, T5, T6, T7, T8, T9, T10, T11> PacketCodec<B, C> composite(
            PacketCodec<? super B, T1> c1, Function<C, T1> g1,
            PacketCodec<? super B, T2> c2, Function<C, T2> g2,
            PacketCodec<? super B, T3> c3, Function<C, T3> g3,
            PacketCodec<? super B, T4> c4, Function<C, T4> g4,
            PacketCodec<? super B, T5> c5, Function<C, T5> g5,
            PacketCodec<? super B, T6> c6, Function<C, T6> g6,
            PacketCodec<? super B, T7> c7, Function<C, T7> g7,
            PacketCodec<? super B, T8> c8, Function<C, T8> g8,
            PacketCodec<? super B, T9> c9, Function<C, T9> g9,
            PacketCodec<? super B, T10> c10, Function<C, T10> g10,
            PacketCodec<? super B, T11> c11, Function<C, T11> g11,
            Fn11<T1, T2, T3, T4, T5, T6, T7, T8, T9, T10, T11, C> ctor) {
        return new PacketCodec<>() {
            @Override public C decode(B b) {
                return ctor.apply(c1.decode(b), c2.decode(b), c3.decode(b), c4.decode(b), c5.decode(b),
                        c6.decode(b), c7.decode(b), c8.decode(b), c9.decode(b), c10.decode(b), c11.decode(b));
            }
            @Override public void encode(B b, C v) {
                c1.encode(b, g1.apply(v)); c2.encode(b, g2.apply(v)); c3.encode(b, g3.apply(v)); c4.encode(b, g4.apply(v));
                c5.encode(b, g5.apply(v)); c6.encode(b, g6.apply(v)); c7.encode(b, g7.apply(v)); c8.encode(b, g8.apply(v));
                c9.encode(b, g9.apply(v)); c10.encode(b, g10.apply(v)); c11.encode(b, g11.apply(v));
            }
        };
    }

    @FunctionalInterface interface Fn12<T1, T2, T3, T4, T5, T6, T7, T8, T9, T10, T11, T12, R> {
        R apply(T1 a, T2 b, T3 c, T4 d, T5 e, T6 f, T7 g, T8 h, T9 i, T10 j, T11 k, T12 l);
    }
    static <B, C, T1, T2, T3, T4, T5, T6, T7, T8, T9, T10, T11, T12> PacketCodec<B, C> composite(
            PacketCodec<? super B, T1> c1, Function<C, T1> g1,
            PacketCodec<? super B, T2> c2, Function<C, T2> g2,
            PacketCodec<? super B, T3> c3, Function<C, T3> g3,
            PacketCodec<? super B, T4> c4, Function<C, T4> g4,
            PacketCodec<? super B, T5> c5, Function<C, T5> g5,
            PacketCodec<? super B, T6> c6, Function<C, T6> g6,
            PacketCodec<? super B, T7> c7, Function<C, T7> g7,
            PacketCodec<? super B, T8> c8, Function<C, T8> g8,
            PacketCodec<? super B, T9> c9, Function<C, T9> g9,
            PacketCodec<? super B, T10> c10, Function<C, T10> g10,
            PacketCodec<? super B, T11> c11, Function<C, T11> g11,
            PacketCodec<? super B, T12> c12, Function<C, T12> g12,
            Fn12<T1, T2, T3, T4, T5, T6, T7, T8, T9, T10, T11, T12, C> ctor) {
        return new PacketCodec<>() {
            @Override public C decode(B b) {
                return ctor.apply(c1.decode(b), c2.decode(b), c3.decode(b), c4.decode(b), c5.decode(b), c6.decode(b),
                        c7.decode(b), c8.decode(b), c9.decode(b), c10.decode(b), c11.decode(b), c12.decode(b));
            }
            @Override public void encode(B b, C v) {
                c1.encode(b, g1.apply(v)); c2.encode(b, g2.apply(v)); c3.encode(b, g3.apply(v)); c4.encode(b, g4.apply(v));
                c5.encode(b, g5.apply(v)); c6.encode(b, g6.apply(v)); c7.encode(b, g7.apply(v)); c8.encode(b, g8.apply(v));
                c9.encode(b, g9.apply(v)); c10.encode(b, g10.apply(v)); c11.encode(b, g11.apply(v)); c12.encode(b, g12.apply(v));
            }
        };
    }

    //? if >=1.21 {
    static <V> PacketCodec<ByteBuf, V> fromByteBufStreamCodec(StreamCodec<ByteBuf, V> codec) {
        return fromStreamCodec(codec);
    }
    //?}
}
