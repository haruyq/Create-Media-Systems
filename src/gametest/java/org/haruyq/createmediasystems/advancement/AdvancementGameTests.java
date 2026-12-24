package org.haruyq.createmediasystems.advancement;

import org.haruyq.createmediasystems.CreateMediaSystems;
import org.haruyq.createmediasystems.blocks.audio.AudioFeature;
import org.haruyq.createmediasystems.blocks.audio.NoteBlockLocks;
import org.haruyq.createmediasystems.blocks.audio.SpeakerBlock;
import org.haruyq.createmediasystems.blocks.piano.PianoTestPlayers;
import org.haruyq.createmediasystems.blocks.speaker.model301v.Speaker301vBlock;
import org.haruyq.createmediasystems.blocks.speaker.model301v.Speaker301vFeature;
import org.haruyq.createmediasystems.blocks.video.EqualizerBlock;
import org.haruyq.createmediasystems.blocks.video.VideoFeature;
import org.haruyq.createmediasystems.stream.Streams;

import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(CreateMediaSystems.MOD_ID)
@PrefixGameTestTemplate(false)
public class AdvancementGameTests {
    private static boolean done(ServerPlayer player, String id) {
        AdvancementHolder holder = player.server.getAdvancements().get(CreateMediaSystems.id(id));
        return holder != null && player.getAdvancements().getOrStartProgress(holder).isDone();
    }

    @GameTest(template = "empty")
    public static void serverLoadsAllFiftySevenAdvancements(GameTestHelper helper) {
        long count = helper.getLevel().getServer().getAdvancements().getAllAdvancements().stream()
                .filter(holder -> holder.id().getNamespace().equals(CreateMediaSystems.MOD_ID))
                .count();
        helper.assertTrue(count == 57, "Expected 57 CMS advancements loaded on server, found " + count);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void multiCriteriaAdvancementsRequireAllParts(GameTestHelper helper) {
        ServerPlayer player = PianoTestPlayers.near(helper, Vec3.atCenterOf(helper.absolutePos(new BlockPos(2, 2, 2))));

        helper.assertFalse(done(player, "home_theater"), "home_theater should not start done");
        CmsAdvancements.award(player, CmsEvent.LINK_DISPLAY);
        helper.assertFalse(done(player, "home_theater"), "home_theater needs both display link and remote pair");
        CmsAdvancements.award(player, CmsEvent.PAIR_REMOTE);
        helper.assertTrue(done(player, "home_theater"), "home_theater should unlock after both criteria");

        CmsEvent[] tenInstruments = {
                CmsEvent.PLAY_MIDI_KEYBOARD, CmsEvent.PLAY_PX_S1100, CmsEvent.PLAY_GRAND_PIANO,
                CmsEvent.PLAY_MELODICA, CmsEvent.PLAY_KEYTAR, CmsEvent.PLAY_STEELPAN,
                CmsEvent.PLAY_DRUM_KIT, CmsEvent.PLAY_FLUTE, CmsEvent.PLAY_TRUMPET,
                CmsEvent.PLAY_STRATOCASTER
        };
        for (int i = 0; i < tenInstruments.length; i++) {
            CmsAdvancements.awardInstrument(player, tenInstruments[i]);
            if (i == 0) {
                helper.assertTrue(done(player, "first_tone"), "first_tone should unlock on first instrument");
                helper.assertTrue(done(player, "root"), "root should also unlock when playing first instrument");
            }
            if (i < tenInstruments.length - 1) {
                helper.assertFalse(done(player, "one_man_orchestra"), "one_man_orchestra unlocked too early at " + i);
            }
        }
        helper.assertTrue(done(player, "one_man_orchestra"), "one_man_orchestra should unlock after all 10 instruments");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void realBlockInteractionsAwardExpectedAdvancements(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = helper.absolutePos(new BlockPos(2, 2, 2));
        ServerPlayer player = PianoTestPlayers.near(helper, Vec3.atCenterOf(base.south(2)));

        // 1. Karaoke Box: hanging BOZE 301V flipped with wrench on front face
        BlockState hanging = Speaker301vFeature.BLOCK.get().defaultBlockState()
                .setValue(Speaker301vBlock.HANGING, true)
                .setValue(SpeakerBlock.FACING, Direction.NORTH);
        level.setBlockAndUpdate(base, hanging);
        UseOnContext wrenchCtx = new UseOnContext(player, InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(base).relative(Direction.NORTH, 0.5), Direction.NORTH, base, false));
        Speaker301vFeature.BLOCK.get().onWrenched(level.getBlockState(base), wrenchCtx);
        helper.assertTrue(done(player, "karaoke_box"), "karaoke_box should unlock when flipping a hanging 301V");

        // 2. Hands Off the Tuning: lock note block with honeycomb
        BlockPos notePos = base.east(2);
        level.setBlockAndUpdate(notePos, Blocks.NOTE_BLOCK.defaultBlockState());
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.HONEYCOMB));
        NoteBlockLocks.use(level.getBlockState(notePos), level, notePos, player);
        helper.assertTrue(done(player, "do_not_retune"), "do_not_retune should unlock when waxing a note block");

        // 3. Dr. Acoustics: adjust a 6-band equalizer pair beside a Blu-ray player
        BlockPos playerPos = base.west(2);
        BlockPos eq1Pos = playerPos.west();
        BlockPos eq2Pos = eq1Pos.west();
        level.setBlockAndUpdate(playerPos, VideoFeature.VIDEO_PLAYER.get().defaultBlockState());
        level.setBlockAndUpdate(eq1Pos, VideoFeature.EQUALIZER.get().defaultBlockState());
        level.setBlockAndUpdate(eq2Pos, VideoFeature.EQUALIZER.get().defaultBlockState());
        player.setPos(Vec3.atCenterOf(eq2Pos.south()));
        EqualizerBlock.setEqualizer(player, new EqualizerBlock.SetEqualizer(eq2Pos, 0, 3.0f));
        helper.assertTrue(done(player, "dr_acoustics"), "dr_acoustics should unlock when adjusting a 6-band equalizer");

        // 4. Probably Dolby Atmos: L + R speakers linked to same source
        BlockPos sourcePos = base.north(2);
        BlockPos spkL = sourcePos.west();
        BlockPos spkR = sourcePos.east();
        level.setBlockAndUpdate(sourcePos, AudioFeature.DISC_READER.get().defaultBlockState());
        level.setBlockAndUpdate(spkL, AudioFeature.SPEAKER.get().defaultBlockState());
        level.setBlockAndUpdate(spkR, AudioFeature.SPEAKER.get().defaultBlockState());
        ((SpeakerBlock.Entity) level.getBlockEntity(spkL)).configure(level, sourcePos, 1f, Streams.Channel.LEFT);
        ((SpeakerBlock.Entity) level.getBlockEntity(spkR)).configure(level, sourcePos, 1f, Streams.Channel.RIGHT);
        CmsAdvancements.checkStereoSpeakers(player, level, sourcePos);
        helper.assertTrue(done(player, "probably_dolby_atmos"), "probably_dolby_atmos should unlock for L+R speakers");

        helper.succeed();
    }
}
