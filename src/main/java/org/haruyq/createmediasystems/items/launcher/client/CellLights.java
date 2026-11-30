package org.haruyq.createmediasystems.items.launcher.client;

import java.util.function.Consumer;

import org.haruyq.createmediasystems.SableCompat;
import org.haruyq.createmediasystems.client.PointLights;
import org.haruyq.createmediasystems.client.PointLights.Light;
import org.haruyq.createmediasystems.items.launcher.LauncherFeature;
import org.haruyq.createmediasystems.items.launcher.LauncherMechanics;
import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/** The light a held launcher's charged battery magazine casts. */
final class CellLights implements PointLights.Source {
    @Override
    public void collect(PointLights.View view, Consumer<Light> lights) {
        for (var entity : view.entities()) {
            if (entity instanceof Player player && player.getMainHandItem().is(LauncherFeature.DISC_LAUNCHER.get())) {
                launcher(view, player, player.getMainHandItem(), lights);
            }
        }
    }

    private static void launcher(PointLights.View view, Player player, ItemStack gun, Consumer<Light> lights) {
        var mc = Minecraft.getInstance();
        float partial = view.partial();
        var visual = LauncherClient.cellVisual(gun, view.level(), partial);
        if (visual.strength() <= 0) return;
        var motion = visual.motion();
        var path = visual.pose();
        Vec3 position;
        if (player == mc.player && mc.options.getCameraType().isFirstPerson()) {
            PoseStack local = new PoseStack();
            LauncherClient.gunSpace(local, motion, player.getMainArm() == HumanoidArm.RIGHT ? 1 : -1, LauncherClient.bob(player, partial));
            Vector3f point = local.last().pose().transformPosition(new Vector3f(path.x() / 16, path.y() / 16, path.z() / 16));
            point.rotate(view.camera().rotation());
            position = view.camera().getPosition().add(point.x, point.y, point.z);
        } else {
            position = SableCompat.eye(player, partial).add(player.getViewVector(partial).scale(.4))
                    .add(0, -.35 + (path.y() - LauncherMechanics.DOCK_Y) / 24, 0);
        }
        lights.accept(new Light(position, visual.color(), visual.strength() * (.55f + motion.latch() * 1.15f)));
    }
}
