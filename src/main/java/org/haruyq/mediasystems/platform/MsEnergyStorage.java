package org.haruyq.mediasystems.platform;

/** Loader-agnostic FE/energy storage view adapted to NeoForge/Forge capabilities or Fabric energy APIs. */
public interface MsEnergyStorage {
    int receiveEnergy(int maxReceive, boolean simulate);

    int extractEnergy(int maxExtract, boolean simulate);

    int getEnergyStored();

    int getMaxEnergyStored();

    boolean canExtract();

    boolean canReceive();
}
