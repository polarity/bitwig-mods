package com.bitwig.mods.multibuseq;

import bitwig.obf.deN; // document field descriptor
import bitwig.obf.dfg; // serialized string property
import bitwig.obf.dfI; // native Undo change validation
import bitwig.obf.eOU; // property listeners
import bitwig.obf.foz; // native property listener
import bml.api.AddField;
import com.bitwig.flt.document.core.master.Ljp; // project document schema
import com.bitwig.flt.document.core.master.g2L; // project document
import com.bitwig.ramona.core.OLR;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.List;

/** A real project property, using the same serialization/Undo route as Lock States. */
final class ProjectStorage {
    static final String KEY = "polarity_multi_bus_eq";
    static final int ID = 0x4d425101;
    private static dfg property;
    static synchronized void declare(Ljp schema, List<deN> fields) {
        if (fields.stream().anyMatch(f -> f.E3() == ID || KEY.equals(f.WVl()))) throw new IllegalStateException("Multi Bus EQ document field conflict");
        if (property == null) {
            property = new dfg(KEY, ID, Ljp.cfM, "", null, 0, Connections.MAX_CHARACTERS, 410);
            property.cfM("not_engine", Boolean.TRUE);
            property.cfM("dont_send_to_slave", Boolean.TRUE);
        }
        schema.cfM(property, fields);
    }
    static boolean owns(OLR object, int field) { return field == ID && object instanceof g2L; }
    static String read(g2L project) {
        if (property == null || project.nh_().Hnt(KEY) != property) throw new IllegalStateException("Multi Bus EQ project storage is unavailable; restart with the mod enabled");
        return property.TMF(project);
    }
    static void write(g2L project, Connections data) { property.cfM(project, data.encode()); }
    static String value(OLR project) { return cell(project).value; }
    static void set(OLR object, String value, boolean guarded) {
        if (value == null || value.length() > Connections.MAX_CHARACTERS) throw new IllegalArgumentException("Invalid EQ project data");
        Cell cell = cell(object);
        if (cell.value.equals(value)) return;
        g2L project = (g2L) object;
        if (guarded && dfI.Hnt) {
            dfI.cfM(project, property, () -> set(project, value, false));
            return;
        }
        project.cfM(property, project, value); // record the old value and mark the project changed
        String before = cell.value; cell.value = value;
        cell.rates.restore(value);
        cell.listeners.fireValueChanged(property.cfM(project), value, before);
        InverseLinks.changed(project);
    }
    static void listen(OLR object, foz listener, boolean add) {
        if (add) cell(object).listeners.addListener(listener); else cell(object).listeners.removeListener(listener);
    }
    private static Cell cell(OLR object) {
        Object present = Fields.DATA.get(object);
        if (present instanceof Cell cell) return cell;
        Cell created = new Cell();
        Object previous = Fields.DATA.compareAndExchange(object, null, created);
        return previous == null ? created : (Cell) previous;
    }
    static InverseLinks.Runtime runtime(g2L project) {
        Cell cell = cell(project);
        if (cell.runtime == null) cell.runtime = new InverseLinks.Runtime(project);
        return cell.runtime;
    }
    static AnalyzerRates analyzerRates(g2L project) { return cell(project).rates; }
    private static final class Cell { String value = ""; final eOU listeners = new eOU(); final AnalyzerRates rates = new AnalyzerRates(); InverseLinks.Runtime runtime; }
    private static final class Fields {
        @AddField(target = g2L.class, name = "multi_bus_eq$data", type = Object.class)
        static final VarHandle DATA = handle();
        private static VarHandle handle() {
            try { return MethodHandles.privateLookupIn(g2L.class, MethodHandles.lookup()).findVarHandle(g2L.class, "multi_bus_eq$data", Object.class); }
            catch (ReflectiveOperationException error) { throw new ExceptionInInitializerError(error); }
        }
    }
}
