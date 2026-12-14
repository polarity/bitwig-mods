package com.bitwig.mods.recipelab;

import java.util.List;

/** Limit rollback recovery to one inserted slot with every original object still in order. */
final class RestoredOwnership {
    static <T> T candidate(List<? extends T> original, List<? extends T> current, int slot) {
        if (slot < 0 || slot > original.size() || current.size() != original.size() + 1)
            throw new IllegalStateException("Cannot identify the rolled-back recipe device; inspect Undo.");
        for (int i = 0; i < original.size(); i++)
            if (original.get(i) != current.get(i < slot ? i : i + 1))
                throw new IllegalStateException("Original device chain changed during rollback; inspect Undo.");
        T candidate = current.get(slot);
        for (T retained : original) if (retained == candidate)
            throw new IllegalStateException("Rolled-back recipe ownership is ambiguous; inspect Undo.");
        return candidate;
    }
}
