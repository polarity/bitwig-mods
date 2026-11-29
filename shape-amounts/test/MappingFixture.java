package com.bitwig.flt.document.core.master.device;

import bitwig.obf.pZK;
import bitwig.obf.ssE;
import com.bitwig.flt.document.core.iface.clipboard.modulation.bNN;
import com.bitwig.flt.document.core.iface.ijY;
import com.bitwig.ramona.core.qAF;

/** An Inspector list entry backed by an unattached stock mapping's Amount property. */
public final class MappingFixture extends YIK implements pZK {
    public ijY destination;
    public qAF propertyOverride;
    private final ssE source;
    private final dr2 mapping = new dr2();

    public MappingFixture(ssE source, ijY destination, double amount) {
        this.source = source;
        this.destination = destination;
        mapping.Bqk().setDoubleValue(amount);
    }

    @Override public ssE unz() { return source; }
    @Override public ijY Anf() { return destination; }
    @Override public qAF Bqk() { return propertyOverride == null ? mapping.Bqk() : propertyOverride; }
    @Override public double byf() { return mapping.byf(); }
    @Override public bNN beI() { throw new AssertionError("Unexpected clipboard access"); }
    @Override public boolean BBg() { return false; }
    @Override public void beI(aoy source) { throw new AssertionError("Unexpected source edit"); }
    @Override public void Hqm() { throw new AssertionError("Unexpected routing edit"); }
    @Override public aoy af() { return null; }
}
