package org.haruyq.createmediasystems.advancement;

import java.util.Optional;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.advancements.Criterion;
import net.minecraft.advancements.critereon.ContextAwarePredicate;
import net.minecraft.advancements.critereon.EntityPredicate;
import net.minecraft.advancements.critereon.SimpleCriterionTrigger;
import net.minecraft.server.level.ServerPlayer;

/**
 * Criterion trigger fired when a player performs a Create: Media Systems milestone or easter egg.
 */
public final class CmsEventTrigger extends SimpleCriterionTrigger<CmsEventTrigger.TriggerInstance> {
    @Override
    public Codec<TriggerInstance> codec() {
        return TriggerInstance.CODEC;
    }

    public void trigger(ServerPlayer player, CmsEvent event) {
        String id = event.id();
        trigger(player, instance -> instance.matches(id));
    }

    public record TriggerInstance(Optional<ContextAwarePredicate> player, String event)
            implements SimpleCriterionTrigger.SimpleInstance {
        public static final Codec<TriggerInstance> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                EntityPredicate.ADVANCEMENT_CODEC.optionalFieldOf("player").forGetter(TriggerInstance::player),
                Codec.STRING.fieldOf("event").forGetter(TriggerInstance::event)
        ).apply(instance, TriggerInstance::new));

        public static Criterion<TriggerInstance> of(CmsEvent event) {
            return AdvancementFeature.CMS_EVENT.get().createCriterion(new TriggerInstance(Optional.empty(), event.id()));
        }

        public boolean matches(String fired) {
            return event.equals(fired);
        }
    }
}
