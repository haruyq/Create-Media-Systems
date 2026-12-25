package org.haruyq.mediasystems.advancement;

//? if >=1.21 {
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
//?} else {
/*import org.haruyq.mediasystems.MediaSystems;

import com.google.gson.JsonObject;

import net.minecraft.advancements.critereon.AbstractCriterionTriggerInstance;
import net.minecraft.advancements.critereon.ContextAwarePredicate;
import net.minecraft.advancements.critereon.DeserializationContext;
import net.minecraft.advancements.critereon.SerializationContext;
import net.minecraft.advancements.critereon.SimpleCriterionTrigger;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.GsonHelper;

public final class CmsEventTrigger extends SimpleCriterionTrigger<CmsEventTrigger.TriggerInstance> {
    static final ResourceLocation ID = MediaSystems.id("cms_event");

    @Override
    public ResourceLocation getId() {
        return ID;
    }

    @Override
    protected TriggerInstance createInstance(JsonObject json, ContextAwarePredicate player,
                                             DeserializationContext context) {
        return new TriggerInstance(player, GsonHelper.getAsString(json, "event"));
    }

    public void trigger(ServerPlayer player, CmsEvent event) {
        String id = event.id();
        trigger(player, instance -> instance.matches(id));
    }

    public static final class TriggerInstance extends AbstractCriterionTriggerInstance {
        private final String event;

        public TriggerInstance(ContextAwarePredicate player, String event) {
            super(ID, player);
            this.event = event;
        }

        public boolean matches(String fired) {
            return event.equals(fired);
        }

        @Override
        public JsonObject serializeToJson(SerializationContext context) {
            JsonObject json = super.serializeToJson(context);
            json.addProperty("event", event);
            return json;
        }
    }
}*/
//?}
