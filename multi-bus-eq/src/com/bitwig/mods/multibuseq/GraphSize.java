package com.bitwig.mods.multibuseq;

import bitwig.obf.ruA; // native minimum/natural/maximum size provider
import bitwig.obf.svm; // native axis size policy

/** Permit our fresh native graph views to fill their container instead of fixing their natural size. */
final class GraphSize implements svm {
    static final GraphSize FILL = new GraphSize();
    private GraphSize() { }
    @Override public long cfM(ruA sizes) { return 0; }
    @Override public long MRY(ruA sizes) { return sizes.MRY(); }
    @Override public long Hnt(ruA sizes) { return Long.MAX_VALUE; }
}
