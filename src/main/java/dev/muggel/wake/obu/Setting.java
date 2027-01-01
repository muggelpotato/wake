package dev.muggel.wake.obu;

import io.github.openboatutils.protocol.channels.OBUSettingsPacket;

import java.util.List;
import java.util.function.Function;

record Setting(String name, float defaultValue, Function<Float, OBUSettingsPacket> packet) {
    static final List<Setting> ALL = List.of(
            new Setting("stepsize", 0, OBUSettingsPacket.StepSize::new));
}