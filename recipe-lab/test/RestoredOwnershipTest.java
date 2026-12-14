package com.bitwig.mods.recipelab;

import java.util.List;

public final class RestoredOwnershipTest {
    private static int checks;
    public static void main(String[] args) {
        Object instrument = new Object(), fx = new Object(), restored = new Object();
        check(RestoredOwnership.candidate(List.of(), List.of(restored), 0) == restored);
        check(RestoredOwnership.candidate(List.of(fx), List.of(restored, fx), 0) == restored);
        check(RestoredOwnership.candidate(List.of(instrument, fx), List.of(instrument, restored, fx), 1) == restored);
        check(RestoredOwnership.candidate(List.of(instrument), List.of(instrument, restored), 1) == restored);
        refuses(List.of(instrument, fx), List.of(fx, restored, instrument), 1);
        refuses(List.of(fx), List.of(restored), 0);
        refuses(List.of(fx), List.of(restored, fx, new Object()), 0);
        refuses(List.of(fx), List.of(restored, fx), -1);
        refuses(List.of(fx), List.of(restored, fx), 2);
        refuses(List.of(fx), List.of(fx, fx), 0);
        // Equality and a matching display name do not establish original object identity.
        refuses(List.of(new String("user FX")), List.of(restored, new String("user FX")), 0);
        System.out.println("RESTORED_OWNERSHIP_TEST_OK checks=" + checks);
    }
    private static void refuses(List<?> original, List<?> current, int slot) {
        try { RestoredOwnership.candidate(original, current, slot); throw new AssertionError("Unsafe ownership accepted"); }
        catch (IllegalStateException expected) { checks++; }
    }
    private static void check(boolean value) { checks++; if (!value) throw new AssertionError(); }
}
