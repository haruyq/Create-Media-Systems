package org.haruyq.mediasystems.platform.fabric.mixin;

import java.util.concurrent.CompletableFuture;

import org.haruyq.mediasystems.platform.fabric.FabricBridgeHooks;
import org.haruyq.mediasystems.playback.CustomAudioStreamSound;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;

import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.resources.ResourceLocation;

@Mixin(SoundEngine.class)
public abstract class FabricSoundEngineMixin {
    @Inject(method = "loadLibrary", at = @At("TAIL"))
    private void mediaSystems$onLoadLibrary(CallbackInfo ci) {
        FabricBridgeHooks.Client.fireSoundEngineLoad();
    }

    @Inject(method = "play(Lnet/minecraft/client/resources/sounds/SoundInstance;)V", at = @At("HEAD"), cancellable = true)
    private void mediaSystems$onPlaySound(SoundInstance sound, CallbackInfo ci) {
        if (FabricBridgeHooks.Client.shouldMuteSound(sound)) {
            ci.cancel();
        }
    }

    @WrapOperation(method = "play(Lnet/minecraft/client/resources/sounds/SoundInstance;)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/sounds/SoundBufferLibrary;getStream(Lnet/minecraft/resources/ResourceLocation;Z)Ljava/util/concurrent/CompletableFuture;"))
    private CompletableFuture<AudioStream> mediaSystems$customStream(
            SoundBufferLibrary buffers, ResourceLocation path, boolean looping,
            Operation<CompletableFuture<AudioStream>> original,
            @Local(argsOnly = true) SoundInstance instance,
            @Local Sound sound) {
        if (instance instanceof CustomAudioStreamSound custom) {
            return custom.getStream(buffers, sound, looping);
        }
        return original.call(buffers, path, looping);
    }
}
