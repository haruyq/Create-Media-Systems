package org.haruyq.mediasystems.blocks.audio.mixin;

import org.haruyq.mediasystems.blocks.audio.Jukeboxes;
import org.haruyq.mediasystems.stream.MediaSource;
import org.haruyq.mediasystems.stream.Streams;

import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
//? if <1.21 {
/*import org.spongepowered.asm.mixin.Shadow;*/
//?}
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
//? if <1.21 {
/*import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;*/
//?}

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.JukeboxBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

@Mixin(JukeboxBlockEntity.class)
public abstract class JukeboxBlockEntityMixin implements MediaSource, Jukeboxes.Legacy120Access {
    @Override
    @Nullable
    public Streams.Source nowPlaying() {
        return Jukeboxes.nowPlaying((JukeboxBlockEntity) (Object) this);
    }

    //? if >=1.21 {
    @Override
    public long mediaSystems$ticksSinceStarted() {
        return 0L;
    }

    @Override
    public void mediaSystems$stopPlaying() {
    }

    /** Every way a disc enters or leaves a jukebox (hand, hopper, command) ends in setTheItem. */
    @Inject(method = "setTheItem", at = @At("TAIL"))
    private void media_systems$restartStream(ItemStack item, CallbackInfo ci) {
        JukeboxBlockEntity self = (JukeboxBlockEntity) (Object) this;
        if (self.getLevel() instanceof ServerLevel level) {
            Jukeboxes.restart(level, self);
        }
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private static void media_systems$tickStream(Level level, BlockPos pos, BlockState state, JukeboxBlockEntity jukebox,
                                          CallbackInfo ci) {
        if (level instanceof ServerLevel server) {
            Jukeboxes.tick(server, jukebox);
        }
    }
    //?} else {
    /*@Shadow
    private long tickCount;

    @Shadow
    private long recordStartedTick;

    @Shadow
    protected abstract void stopPlaying();

    @Override
    public long mediaSystems$ticksSinceStarted() {
        return Math.max(0L, this.tickCount - this.recordStartedTick);
    }

    @Override
    public void mediaSystems$stopPlaying() {
        this.stopPlaying();
    }

    @Inject(method = "setItem", at = @At("TAIL"))
    private void media_systems$restartOnSet(int slot, ItemStack item, CallbackInfo ci) {
        JukeboxBlockEntity self = (JukeboxBlockEntity) (Object) this;
        if (self.getLevel() instanceof ServerLevel level) {
            Jukeboxes.restart(level, self);
        }
    }

    @Inject(method = "removeItem", at = @At("TAIL"))
    private void media_systems$restartOnRemove(int slot, int amount, CallbackInfoReturnable<ItemStack> cir) {
        JukeboxBlockEntity self = (JukeboxBlockEntity) (Object) this;
        if (self.getLevel() instanceof ServerLevel level) {
            Jukeboxes.restart(level, self);
        }
    }

    @Inject(method = "popOutRecord", at = @At("TAIL"))
    private void media_systems$restartOnPop(CallbackInfo ci) {
        JukeboxBlockEntity self = (JukeboxBlockEntity) (Object) this;
        if (self.getLevel() instanceof ServerLevel level) {
            Jukeboxes.restart(level, self);
        }
    }

    @Inject(method = "playRecordTick", at = @At("HEAD"))
    private static void media_systems$tickStream(Level level, BlockPos pos, BlockState state, JukeboxBlockEntity jukebox,
                                                 CallbackInfo ci) {
        if (level instanceof ServerLevel server) {
            Jukeboxes.tick(server, jukebox);
        }
    }*/
    //?}
}
