package com.bitwig.mods.recipelab;

import java.util.List;

/** Host-independent acceptance rules shared by serialized and loaded trees. */
final class PresetPolicy {
    record Device(boolean nativeDevice, boolean audioEffect) {}
    static void rejectMedia(boolean media) {
        if(media)throw new IllegalArgumentException("Media-bearing presets are not supported yet; choose a self-contained native FX preset.");
    }
    static int validate(boolean media, List<Device> devices) {
        rejectMedia(media);
        if(devices.isEmpty() || devices.size()>64)throw new IllegalArgumentException("Preset must contain 1 to 64 native audio FX devices.");
        for(var device:devices)if(!device.nativeDevice() || !device.audioEffect())
            throw new IllegalArgumentException("Unsupported nested instrument, note FX or plug-in in preset.");
        return devices.size();
    }
}
