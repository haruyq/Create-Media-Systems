package org.haruyq.mediasystems.client;

import java.util.function.Supplier;

import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;

/**
 * Exposes {@link RenderStateShard}'s protected static shards and inner classes as {@code public} for MC 1.20.1
 * (where they were package/subclass-protected before MC 1.21 made them public).
 */
public final class MsRenderState extends RenderStateShard {
    public static final TextureStateShard BLOCK_SHEET_SHARD = BLOCK_SHEET;
    public static final EmptyTextureStateShard NO_TEXTURE_SHARD = NO_TEXTURE;
    public static final WriteMaskStateShard COLOR_WRITE_SHARD = COLOR_WRITE;
    public static final WriteMaskStateShard COLOR_DEPTH_WRITE_SHARD = COLOR_DEPTH_WRITE;
    public static final LightmapStateShard LIGHTMAP_SHARD = LIGHTMAP;
    public static final LightmapStateShard NO_LIGHTMAP_SHARD = NO_LIGHTMAP;
    public static final TransparencyStateShard LIGHTNING_TRANSPARENCY_SHARD = LIGHTNING_TRANSPARENCY;
    public static final TransparencyStateShard TRANSLUCENT_TRANSPARENCY_SHARD = TRANSLUCENT_TRANSPARENCY;
    public static final TransparencyStateShard ADDITIVE_TRANSPARENCY_SHARD = ADDITIVE_TRANSPARENCY;
    public static final TransparencyStateShard NO_TRANSPARENCY_SHARD = NO_TRANSPARENCY;
    public static final CullStateShard NO_CULL_SHARD = NO_CULL;
    public static final CullStateShard CULL_SHARD = CULL;
    public static final LayeringStateShard POLYGON_OFFSET_LAYERING_SHARD = POLYGON_OFFSET_LAYERING;
    public static final LayeringStateShard NO_LAYERING_SHARD = NO_LAYERING;
    public static final OverlayStateShard OVERLAY_SHARD = OVERLAY;
    public static final OverlayStateShard NO_OVERLAY_SHARD = NO_OVERLAY;
    public static final ShaderStateShard RENDERTYPE_ENTITY_CUTOUT_NO_CULL_SHADER_SHARD = RENDERTYPE_ENTITY_CUTOUT_NO_CULL_SHADER;
    public static final ShaderStateShard RENDERTYPE_TEXT_SHADER_SHARD = RENDERTYPE_TEXT_SHADER;
    public static final ShaderStateShard POSITION_COLOR_SHADER_SHARD = POSITION_COLOR_SHADER;
    public static final ShaderStateShard RENDERTYPE_TRANSLUCENT_SHADER_SHARD = RENDERTYPE_TRANSLUCENT_SHADER;

    public static final class ShaderState extends ShaderStateShard {
        public ShaderState(Supplier<ShaderInstance> shader) {
            super(shader);
        }
    }

    public static final class TextureState extends TextureStateShard {
        public TextureState(ResourceLocation texture, boolean blur, boolean mipmap) {
            super(texture, blur, mipmap);
        }
    }

    public static final class EmptyTextureState extends EmptyTextureStateShard {
        public EmptyTextureState(Runnable setupState, Runnable clearState) {
            super(setupState, clearState);
        }
    }

    private MsRenderState() {
        super("media_systems_render_state", () -> {}, () -> {});
    }
}
