package org.haruyq.mediasystems.platform.fabric;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

import org.haruyq.mediasystems.MediaSystems;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import com.mojang.math.Transformation;

import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.BlockModel;
import net.minecraft.client.renderer.block.model.ItemOverrides;
import net.minecraft.client.renderer.block.model.ItemTransforms;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.Material;
import net.minecraft.client.resources.model.ModelBaker;
import net.minecraft.client.resources.model.ModelState;
import net.minecraft.client.resources.model.SimpleBakedModel;
import net.minecraft.client.resources.model.UnbakedModel;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Lightweight Fabric {@link ModelLoadingPlugin} directly interpreting Media Systems' {@code neoforge:obj} (180 models)
 * and {@code neoforge:composite} (5 models) JSON definitions so zero model files need to be duplicated across loaders.
 */
final class FabricObjModelLoader {
    private static final org.slf4j.Logger LOGGER = LogUtils.getLogger();

    private FabricObjModelLoader() {
    }

    @Nullable
    static UnbakedModel tryResolve(ResourceLocation modelId) {
        if (!MediaSystems.MOD_ID.equals(modelId.getNamespace())) {
            return null;
        }
        ResourceManager resources = Minecraft.getInstance().getResourceManager();
        ResourceLocation jsonLoc = new ResourceLocation(
                modelId.getNamespace(), "models/" + modelId.getPath() + ".json");
        Optional<Resource> res = resources.getResource(jsonLoc);
        if (res.isEmpty()) {
            return null;
        }
        try (BufferedReader reader = res.get().openAsReader()) {
            JsonElement parsed = JsonParser.parseReader(reader);
            if (!parsed.isJsonObject()) {
                return null;
            }
            return parseModelObject(modelId, parsed.getAsJsonObject(), resources);
        } catch (Exception e) {
            LOGGER.error("Failed to inspect custom model {}", modelId, e);
            return null;
        }
    }

    @Nullable
    private static UnbakedModel parseModelObject(ResourceLocation debugId, JsonObject json, ResourceManager resources)
            throws IOException {
        if (!json.has("loader") || !json.get("loader").isJsonPrimitive()) {
            return null;
        }
        String loader = json.get("loader").getAsString();
        if ("neoforge:obj".equals(loader) || "forge:obj".equals(loader)) {
            return parseObjModel(debugId, json, resources);
        }
        if ("neoforge:composite".equals(loader) || "forge:composite".equals(loader)) {
            return parseCompositeModel(debugId, json, resources);
        }
        return null;
    }

    private static BlockModel parseMetadataBlockModel(JsonObject json) {
        JsonObject clean = new JsonObject();
        if (json.has("parent")) clean.add("parent", json.get("parent"));
        if (json.has("display")) clean.add("display", json.get("display"));
        if (json.has("textures")) clean.add("textures", json.get("textures"));
        if (json.has("ambientocclusion")) clean.add("ambientocclusion", json.get("ambientocclusion"));
        if (json.has("gui_light")) clean.add("gui_light", json.get("gui_light"));
        return BlockModel.fromString(clean.toString());
    }

    private static UnbakedModel parseCompositeModel(ResourceLocation debugId, JsonObject json, ResourceManager resources)
            throws IOException {
        BlockModel meta = parseMetadataBlockModel(json);
        Map<String, UnbakedModel> children = new LinkedHashMap<>();
        if (json.has("children") && json.get("children").isJsonObject()) {
            JsonObject childObj = json.getAsJsonObject("children");
            for (var entry : childObj.entrySet()) {
                if (!entry.getValue().isJsonObject()) continue;
                JsonObject childJson = entry.getValue().getAsJsonObject();
                UnbakedModel custom = parseModelObject(
                        new ResourceLocation(debugId.getNamespace(), debugId.getPath() + "/" + entry.getKey()),
                        childJson, resources);
                if (custom != null) {
                    children.put(entry.getKey(), custom);
                } else {
                    children.put(entry.getKey(), BlockModel.fromString(childJson.toString()));
                }
            }
        }
        boolean ao = !json.has("ambientocclusion") || json.get("ambientocclusion").getAsBoolean();
        return new CompositeUnbakedModel(meta, children, ao);
    }

    private static UnbakedModel parseObjModel(ResourceLocation debugId, JsonObject json, ResourceManager resources)
            throws IOException {
        BlockModel meta = parseMetadataBlockModel(json);
        ResourceLocation objLoc = new ResourceLocation(json.get("model").getAsString());
        boolean shadeQuads = !json.has("shade_quads") || json.get("shade_quads").getAsBoolean();
        boolean ambientOcclusion = !json.has("ambientocclusion") || json.get("ambientocclusion").getAsBoolean();
        boolean flipV = (json.has("flip_v") && json.get("flip_v").getAsBoolean())
                || (json.has("flip-v") && json.get("flip-v").getAsBoolean());
        Map<String, String> textureMap = new HashMap<>();
        if (json.has("textures") && json.get("textures").isJsonObject()) {
            for (var e : json.getAsJsonObject("textures").entrySet()) {
                if (e.getValue().isJsonPrimitive()) {
                    textureMap.put(e.getKey(), e.getValue().getAsString());
                }
            }
        }
        ObjGeometry geometry = loadObjGeometry(objLoc, resources, textureMap);
        return new ObjUnbakedModel(meta, geometry, shadeQuads, ambientOcclusion, flipV);
    }

    private record MtlDef(float r, float g, float b, float a, @Nullable ResourceLocation texture) {
        static final MtlDef DEFAULT = new MtlDef(1f, 1f, 1f, 1f, null);
    }

    private record ObjFace(int[] vIdx, int[] vtIdx, int[] vnIdx, String material) {
    }

    private record ObjGeometry(
            List<Vector3f> positions,
            List<float[]> uvs,
            List<Vector3f> normals,
            List<ObjFace> faces,
            Map<String, MtlDef> materials) {
    }

    private static ObjGeometry loadObjGeometry(ResourceLocation objLoc, ResourceManager resources,
                                               Map<String, String> textureOverrides) throws IOException {
        Optional<Resource> objRes = resources.getResource(objLoc);
        if (objRes.isEmpty()) {
            LOGGER.warn("Missing OBJ resource: {}", objLoc);
            return new ObjGeometry(List.of(), List.of(), List.of(), List.of(), Map.of());
        }
        List<Vector3f> positions = new ArrayList<>();
        List<float[]> uvs = new ArrayList<>();
        List<Vector3f> normals = new ArrayList<>();
        List<ObjFace> faces = new ArrayList<>();
        Map<String, MtlDef> materials = new HashMap<>();
        String currentMtl = "";

        try (BufferedReader br = new BufferedReader(new InputStreamReader(objRes.get().open(), StandardCharsets.UTF_8))) {
            String rawLine;
            while ((rawLine = br.readLine()) != null) {
                String line = rawLine.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                String[] parts = line.split("\\s+");
                switch (parts[0]) {
                    case "v" -> {
                        if (parts.length >= 4) {
                            positions.add(new Vector3f(
                                    Float.parseFloat(parts[1]),
                                    Float.parseFloat(parts[2]),
                                    Float.parseFloat(parts[3])));
                        }
                    }
                    case "vt" -> {
                        if (parts.length >= 3) {
                            uvs.add(new float[] {Float.parseFloat(parts[1]), Float.parseFloat(parts[2])});
                        }
                    }
                    case "vn" -> {
                        if (parts.length >= 4) {
                            normals.add(new Vector3f(
                                    Float.parseFloat(parts[1]),
                                    Float.parseFloat(parts[2]),
                                    Float.parseFloat(parts[3])).normalize());
                        }
                    }
                    case "mtllib" -> {
                        if (parts.length >= 2) {
                            String mtlRel = line.substring(line.indexOf(' ') + 1).trim();
                            ResourceLocation mtlLoc = resolveSibling(objLoc, mtlRel);
                            loadMtl(mtlLoc, resources, textureOverrides, materials);
                        }
                    }
                    case "usemtl" -> {
                        if (parts.length >= 2) {
                            currentMtl = line.substring(line.indexOf(' ') + 1).trim();
                        }
                    }
                    case "f" -> {
                        int count = parts.length - 1;
                        if (count < 3) break;
                        int[] vi = new int[count];
                        int[] ti = new int[count];
                        int[] ni = new int[count];
                        for (int i = 0; i < count; i++) {
                            String[] seg = parts[i + 1].split("/", -1);
                            vi[i] = resolveIndex(seg[0], positions.size());
                            ti[i] = seg.length > 1 && !seg[1].isEmpty() ? resolveIndex(seg[1], uvs.size()) : -1;
                            ni[i] = seg.length > 2 && !seg[2].isEmpty() ? resolveIndex(seg[2], normals.size()) : -1;
                        }
                        if (count == 3) {
                            faces.add(new ObjFace(
                                    new int[] {vi[0], vi[1], vi[2], vi[2]},
                                    new int[] {ti[0], ti[1], ti[2], ti[2]},
                                    new int[] {ni[0], ni[1], ni[2], ni[2]},
                                    currentMtl));
                        } else if (count == 4) {
                            faces.add(new ObjFace(vi, ti, ni, currentMtl));
                        } else {
                            // Fan convex n-gons into quads/degenerate quads.
                            for (int i = 1; i + 1 < count; i += 2) {
                                int i2 = i + 1;
                                int i3 = (i + 2 < count) ? (i + 2) : i2;
                                faces.add(new ObjFace(
                                        new int[] {vi[0], vi[i], vi[i2], vi[i3]},
                                        new int[] {ti[0], ti[i], ti[i2], ti[i3]},
                                        new int[] {ni[0], ni[i], ni[i2], ni[i3]},
                                        currentMtl));
                            }
                        }
                    }
                    default -> {
                    }
                }
            }
        }
        return new ObjGeometry(positions, uvs, normals, faces, materials);
    }

    private static int resolveIndex(String token, int size) {
        int raw = Integer.parseInt(token);
        return raw < 0 ? size + raw : raw - 1;
    }

    private static ResourceLocation resolveSibling(ResourceLocation base, String relative) {
        if (relative.contains(":")) {
            return new ResourceLocation(relative);
        }
        String path = base.getPath();
        int slash = path.lastIndexOf('/');
        String dir = slash >= 0 ? path.substring(0, slash + 1) : "";
        return new ResourceLocation(base.getNamespace(), dir + relative);
    }

    private static void loadMtl(ResourceLocation mtlLoc, ResourceManager resources,
                                Map<String, String> textureOverrides, Map<String, MtlDef> out) {
        Optional<Resource> res = resources.getResource(mtlLoc);
        if (res.isEmpty()) {
            LOGGER.warn("Missing MTL resource: {}", mtlLoc);
            return;
        }
        String name = null;
        float r = 1f, g = 1f, b = 1f, a = 1f;
        ResourceLocation tex = null;
        try (BufferedReader br = new BufferedReader(new InputStreamReader(res.get().open(), StandardCharsets.UTF_8))) {
            String rawLine;
            while ((rawLine = br.readLine()) != null) {
                String line = rawLine.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                String[] parts = line.split("\\s+");
                switch (parts[0]) {
                    case "newmtl" -> {
                        if (name != null) {
                            out.put(name, new MtlDef(r, g, b, a, tex));
                        }
                        name = line.substring(line.indexOf(' ') + 1).trim();
                        r = 1f; g = 1f; b = 1f; a = 1f;
                        tex = null;
                    }
                    case "Kd" -> {
                        if (parts.length >= 4) {
                            r = Float.parseFloat(parts[1]);
                            g = Float.parseFloat(parts[2]);
                            b = Float.parseFloat(parts[3]);
                        }
                    }
                    case "d" -> {
                        if (parts.length >= 2) {
                            a = Float.parseFloat(parts[1]);
                        }
                    }
                    case "map_Kd" -> {
                        if (parts.length >= 2) {
                            String rawTex = parts[parts.length - 1];
                            if (rawTex.startsWith("#")) {
                                String alias = rawTex.substring(1);
                                rawTex = textureOverrides.getOrDefault(alias, rawTex);
                            }
                            if (!rawTex.startsWith("#")) {
                                tex = new ResourceLocation(rawTex);
                            }
                        }
                    }
                    default -> {
                    }
                }
            }
            if (name != null) {
                out.put(name, new MtlDef(r, g, b, a, tex));
            }
        } catch (IOException e) {
            LOGGER.error("Failed reading MTL {}", mtlLoc, e);
        }
    }

    private static final class ObjUnbakedModel extends BlockModel {
        private final BlockModel meta;
        private final ObjGeometry geometry;
        private final boolean shadeQuads;
        private final boolean ambientOcclusion;
        private final boolean flipV;

        ObjUnbakedModel(BlockModel meta, ObjGeometry geometry, boolean shadeQuads,
                        boolean ambientOcclusion, boolean flipV) {
            super(null, List.of(), Map.of(), ambientOcclusion, null, ItemTransforms.NO_TRANSFORMS, List.of());
            this.meta = meta;
            this.geometry = geometry;
            this.shadeQuads = shadeQuads;
            this.ambientOcclusion = ambientOcclusion;
            this.flipV = flipV;
        }

        @Override
        public Collection<ResourceLocation> getDependencies() {
            return meta.getDependencies();
        }

        @Override
        public void resolveParents(Function<ResourceLocation, UnbakedModel> resolver) {
            meta.resolveParents(resolver);
            this.parent = meta;
        }

        @Override
        public boolean hasAmbientOcclusion() {
            return ambientOcclusion;
        }

        @Override
        public BlockModel.GuiLight getGuiLight() {
            return meta.getGuiLight();
        }

        @Override
        public ItemTransforms getTransforms() {
            return meta.getTransforms();
        }

        @Override
        public boolean hasTexture(String textureName) {
            return meta.hasTexture(textureName);
        }

        @Override
        public Material getMaterial(String textureName) {
            return meta.getMaterial(textureName);
        }

        @Override
        public BakedModel bake(ModelBaker baker, Function<Material, TextureAtlasSprite> spriteGetter,
                               ModelState modelState, ResourceLocation location) {
            return bake(baker, this, spriteGetter, modelState, location, true);
        }

        @Override
        public BakedModel bake(ModelBaker baker, BlockModel owner, Function<Material, TextureAtlasSprite> spriteGetter,
                               ModelState modelState, ResourceLocation location, boolean guiLight3d) {
            Transformation rotation = modelState.getRotation();
            Matrix4f posMat = new Matrix4f();
            Matrix3f normMat = new Matrix3f();
            if (!rotation.equals(Transformation.identity())) {
                // Blockstate rotations pivot around block center (0.5, 0.5, 0.5).
                posMat.translate(0.5f, 0.5f, 0.5f);
                posMat.mul(rotation.getMatrix());
                posMat.translate(-0.5f, -0.5f, -0.5f);
                posMat.normal(normMat);
            }

            TextureAtlasSprite particle = resolveParticleSprite(owner, geometry, spriteGetter);
            List<BakedQuad> quads = new ArrayList<>(geometry.faces.size());
            Map<Direction, List<BakedQuad>> culled = new EnumMap<>(Direction.class);
            for (Direction d : Direction.values()) {
                culled.put(d, List.of());
            }

            Vector4f v4 = new Vector4f();
            Vector3f n3 = new Vector3f();
            Vector3f[] fv = new Vector3f[] {new Vector3f(), new Vector3f(), new Vector3f(), new Vector3f()};
            Vector3f[] fn = new Vector3f[] {new Vector3f(), new Vector3f(), new Vector3f(), new Vector3f()};

            for (ObjFace face : geometry.faces) {
                MtlDef mtl = geometry.materials.getOrDefault(face.material, MtlDef.DEFAULT);
                TextureAtlasSprite sprite = mtl.texture != null
                        ? spriteGetter.apply(new Material(InventoryMenu.BLOCK_ATLAS, mtl.texture))
                        : particle;

                boolean valid = true;
                for (int i = 0; i < 4; i++) {
                    int idx = face.vIdx[i];
                    if (idx < 0 || idx >= geometry.positions.size()) {
                        valid = false;
                        break;
                    }
                    Vector3f p = geometry.positions.get(idx);
                    v4.set(p.x, p.y, p.z, 1.0f).mul(posMat);
                    fv[i].set(v4.x, v4.y, v4.z);
                }
                if (!valid) continue;

                // Compute geometric face normal as fallback / face direction.
                Vector3f e1 = new Vector3f(fv[1]).sub(fv[0]);
                Vector3f e2 = new Vector3f(fv[2]).sub(fv[0]);
                Vector3f faceNorm = e1.cross(e2);
                if (faceNorm.lengthSquared() < 1e-12f) {
                    faceNorm.set(0, 1, 0);
                } else {
                    faceNorm.normalize();
                }
                Direction dir = Direction.getNearest(faceNorm.x, faceNorm.y, faceNorm.z);

                int abgr = packAbgr(mtl.r, mtl.g, mtl.b, mtl.a);
                int[] data = new int[32]; // 4 vertices * 8 ints (DefaultVertexFormat.BLOCK)
                for (int i = 0; i < 4; i++) {
                    int ti = face.vtIdx[i];
                    float tu = (ti >= 0 && ti < geometry.uvs.size()) ? geometry.uvs.get(ti)[0] : 0f;
                    float tv = (ti >= 0 && ti < geometry.uvs.size()) ? geometry.uvs.get(ti)[1] : 0f;
                    if (flipV) {
                        tv = 1f - tv;
                    }
                    float u = Mth.lerp(tu, sprite.getU0(), sprite.getU1());
                    float v = Mth.lerp(tv, sprite.getV0(), sprite.getV1());

                    int ni = face.vnIdx[i];
                    if (ni >= 0 && ni < geometry.normals.size()) {
                        n3.set(geometry.normals.get(ni)).mul(normMat);
                        if (n3.lengthSquared() > 1e-12f) n3.normalize();
                        else n3.set(faceNorm);
                    } else {
                        n3.set(faceNorm);
                    }
                    fn[i].set(n3);

                    int base = i * 8;
                    data[base] = Float.floatToRawIntBits(fv[i].x);
                    data[base + 1] = Float.floatToRawIntBits(fv[i].y);
                    data[base + 2] = Float.floatToRawIntBits(fv[i].z);
                    data[base + 3] = abgr;
                    data[base + 4] = Float.floatToRawIntBits(u);
                    data[base + 5] = Float.floatToRawIntBits(v);
                    data[base + 6] = 0; // UV2 / lightmap (filled by renderer)
                    data[base + 7] = packNormal(fn[i].x, fn[i].y, fn[i].z);
                }
                quads.add(new BakedQuad(data, -1, dir, sprite, shadeQuads));
            }

            ItemTransforms transforms = owner.getTransforms();
            boolean guiLight = owner.getGuiLight().lightLikeBlock();
            return new SimpleBakedModel(quads, culled, ambientOcclusion, guiLight, guiLight3d, particle, transforms, ItemOverrides.EMPTY);
        }

        private static TextureAtlasSprite resolveParticleSprite(BlockModel meta, ObjGeometry geometry,
                                                                Function<Material, TextureAtlasSprite> spriteGetter) {
            if (meta.hasTexture("particle")) {
                return spriteGetter.apply(meta.getMaterial("particle"));
            }
            for (MtlDef mtl : geometry.materials.values()) {
                if (mtl.texture != null) {
                    return spriteGetter.apply(new Material(InventoryMenu.BLOCK_ATLAS, mtl.texture));
                }
            }
            return spriteGetter.apply(new Material(InventoryMenu.BLOCK_ATLAS, MissingTextureAtlasSprite.getLocation()));
        }

        private static int packAbgr(float r, float g, float b, float a) {
            int ri = Mth.clamp(Math.round(r * 255f), 0, 255);
            int gi = Mth.clamp(Math.round(g * 255f), 0, 255);
            int bi = Mth.clamp(Math.round(b * 255f), 0, 255);
            int ai = Mth.clamp(Math.round(a * 255f), 0, 255);
            return (ai << 24) | (bi << 16) | (gi << 8) | ri;
        }

        private static int packNormal(float x, float y, float z) {
            int nx = ((int) (Mth.clamp(x, -1f, 1f) * 127f)) & 0xFF;
            int ny = ((int) (Mth.clamp(y, -1f, 1f) * 127f)) & 0xFF;
            int nz = ((int) (Mth.clamp(z, -1f, 1f) * 127f)) & 0xFF;
            return nx | (ny << 8) | (nz << 16);
        }
    }

    private static final class CompositeUnbakedModel extends BlockModel {
        private final BlockModel meta;
        private final Map<String, UnbakedModel> children;
        private final boolean ambientOcclusion;

        CompositeUnbakedModel(BlockModel meta, Map<String, UnbakedModel> children, boolean ambientOcclusion) {
            super(null, List.of(), Map.of(), ambientOcclusion, null, ItemTransforms.NO_TRANSFORMS, List.of());
            this.meta = meta;
            this.children = children;
            this.ambientOcclusion = ambientOcclusion;
        }

        @Override
        public Collection<ResourceLocation> getDependencies() {
            List<ResourceLocation> deps = new ArrayList<>(meta.getDependencies());
            for (UnbakedModel child : children.values()) {
                deps.addAll(child.getDependencies());
            }
            return deps;
        }

        @Override
        public void resolveParents(Function<ResourceLocation, UnbakedModel> resolver) {
            meta.resolveParents(resolver);
            this.parent = meta;
            for (UnbakedModel child : children.values()) {
                child.resolveParents(resolver);
            }
        }

        @Override
        public boolean hasAmbientOcclusion() {
            return ambientOcclusion;
        }

        @Override
        public BlockModel.GuiLight getGuiLight() {
            return meta.getGuiLight();
        }

        @Override
        public ItemTransforms getTransforms() {
            return meta.getTransforms();
        }

        @Override
        public boolean hasTexture(String textureName) {
            return meta.hasTexture(textureName);
        }

        @Override
        public Material getMaterial(String textureName) {
            return meta.getMaterial(textureName);
        }

        @Override
        public BakedModel bake(ModelBaker baker, Function<Material, TextureAtlasSprite> spriteGetter,
                               ModelState modelState, ResourceLocation location) {
            return bake(baker, this, spriteGetter, modelState, location, true);
        }

        @Override
        public BakedModel bake(ModelBaker baker, BlockModel owner, Function<Material, TextureAtlasSprite> spriteGetter,
                               ModelState modelState, ResourceLocation location, boolean guiLight3d) {
            Map<String, BakedModel> bakedParts = new LinkedHashMap<>();
            TextureAtlasSprite particle = null;
            for (var entry : children.entrySet()) {
                BakedModel baked = entry.getValue().bake(baker, spriteGetter, modelState, location);
                if (baked != null) {
                    bakedParts.put(entry.getKey(), baked);
                    if (particle == null) {
                        particle = baked.getParticleIcon();
                    }
                }
            }
            if (owner.hasTexture("particle")) {
                particle = spriteGetter.apply(owner.getMaterial("particle"));
            }
            if (particle == null) {
                particle = spriteGetter.apply(new Material(InventoryMenu.BLOCK_ATLAS, MissingTextureAtlasSprite.getLocation()));
            }
            return new CompositeBakedModel(
                    Collections.unmodifiableMap(bakedParts),
                    ambientOcclusion,
                    owner.getGuiLight().lightLikeBlock(),
                    particle,
                    owner.getTransforms());
        }
    }

    static final class CompositeBakedModel implements BakedModel {
        private final Map<String, BakedModel> parts;
        private final boolean ao;
        private final boolean usesBlockLight;
        private final TextureAtlasSprite particle;
        private final ItemTransforms transforms;

        CompositeBakedModel(Map<String, BakedModel> parts, boolean ao, boolean usesBlockLight,
                            TextureAtlasSprite particle, ItemTransforms transforms) {
            this.parts = parts;
            this.ao = ao;
            this.usesBlockLight = usesBlockLight;
            this.particle = particle;
            this.transforms = transforms;
        }

        @Nullable
        BakedModel getPart(String name) {
            return parts.get(name);
        }

        @Override
        public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource rand) {
            List<BakedQuad> out = new ArrayList<>();
            for (BakedModel part : parts.values()) {
                out.addAll(part.getQuads(state, side, rand));
            }
            return out;
        }

        @Override public boolean useAmbientOcclusion() { return ao; }
        @Override public boolean isGui3d() { return true; }
        @Override public boolean usesBlockLight() { return usesBlockLight; }
        @Override public boolean isCustomRenderer() { return false; }
        @Override public TextureAtlasSprite getParticleIcon() { return particle; }
        @Override public ItemTransforms getTransforms() { return transforms; }
        @Override public ItemOverrides getOverrides() { return ItemOverrides.EMPTY; }
    }
}
