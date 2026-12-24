package org.haruyq.mediasystems.items;

/**
 * Marker interface for items whose data/component updates while staying on the same hotbar slot must not trigger
 * the vanilla re-equip bobbing animation (handled natively on NeoForge/Forge and via mixin on Fabric).
 */
public interface NoReequipAnimationItem {
}
