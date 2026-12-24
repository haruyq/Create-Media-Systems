package org.haruyq.createmediasystems;

import java.util.List;

import net.minecraft.network.chat.Component;

/**
 * Block entities that display live status lines in the device HUD overlay when inspected
 * (while sneaking or holding a CMS tool such as the Tuning Wrench or Range Quill).
 */
public interface DeviceInfo {
    boolean addToDeviceTooltip(List<Component> tooltip, boolean sneaking);
}
