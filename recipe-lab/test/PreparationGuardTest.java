package com.bitwig.mods.recipelab;

import java.util.ArrayList;
import java.util.List;

public final class PreparationGuardTest {
    private static int checks;
    public static void main(String[] args) {
        Object filter = new Object(), original = new Object();
        var clips = new ArrayList<>(List.of("clip:9:2:unmuted"));
        var devices = new ArrayList<>(List.of(filter, original));
        var guard = new PreparationGuard(clips, devices);
        guard.verify(clips, devices); checks++;
        clips.clear(); devices.clear();
        guard.verify(List.of("clip:9:2:unmuted"), List.of(filter, original)); checks++;
        refuses(guard, List.of(), List.of(filter, original));
        refuses(guard, List.of("clip:12:2:unmuted"), List.of(filter, original));
        refuses(guard, List.of("clip:9:2:muted"), List.of(filter, original));
        refuses(guard, List.of("clip:9:2:unmuted", "overlap"), List.of(filter, original));
        refuses(guard, guard.clips(), List.of(original));
        refuses(guard, guard.clips(), List.of(filter, original, new Object()));
        refuses(guard, guard.clips(), List.of(original, filter));
        refuses(guard, guard.clips(), List.of(filter, new Object()));
        System.out.println("PREPARATION_GUARD_TEST_OK checks=" + checks);
    }
    private static void refuses(PreparationGuard guard, List<String> clips, List<?> devices) {
        try { guard.verify(clips, devices); throw new AssertionError("Stale source accepted"); }
        catch (IllegalStateException expected) { checks++; }
    }
}
