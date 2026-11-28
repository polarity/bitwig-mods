package com.bitwig.mods.multibuseq;

import bitwig.obf.aBW; // project window that owns this bottom bar
import bitwig.obf.akC; // screen layout profile
import bitwig.obf.dAa; // native push button
import bitwig.obf.dWb;
import bitwig.obf.dve;
import bitwig.obf.aOV; // native EQ response painter and sampler
import bitwig.obf.aTs; // native spectrum item painter
import bitwig.obf.aTo; // native grouped spectrum painter
import bitwig.obf.iok; // native color
import bitwig.obf.deN; // document field descriptor
import bitwig.obf.foz; // property listener
import bml.api.Arg;
import bml.api.At;
import bml.api.Hook;
import bml.api.This;
import com.bitwig.flt.document.core.master.Ljp; // project schema
import com.bitwig.flt.document.core.master.g2L; // project document
import com.bitwig.graphics.SYo;
import java.util.List;

public final class EqHooks {
    @Hook(target = bitwig.obf.JfX.class, method = "iAj()F", at = At.REPLACE_CALL,
            callOwner = bitwig.obf.JfX.class, call = "LEd()F", id = "analyzer-fall-rate")
    public static float analyzerRate(bitwig.obf.JfX analyzer) { return AnalyzerRates.rate(analyzer); }

    @Hook(target = aBW.class, method = "LEd()Ldve;", at = At.REPLACE_CALL, id = "project-bar-launcher",
            callOwner = akC.class, call = "MRY(LaBW;)Ldve;")
    public static dve projectBar(akC profile, aBW window) {
        dve panelButtons = profile.MRY(window);
        try {
            var launcher = dAa.cfM("Multi EQ", () -> MultiBusEq.show(window));
            launcher.z3I("Show Multi Bus EQ");
            var row = dWb.IwV(5);
            row.UNj(0.5f);
            row.HL(launcher);
            row.HL(panelButtons);
            return row;
        } catch (RuntimeException | LinkageError failure) {
            MultiBusEq.MOD.log("Could not add the Multi EQ button to the project bar", failure);
            return panelButtons;
        }
    }

    @Hook(target = g2L.class, method = "cfM(Lcom/bitwig/ramona/core/Rzi;)V", at = At.BEFORE_RETURN, id = "restore-pairs-after-initialize")
    public static void initialized(@This g2L project) { InverseLinks.changed(project); }

    @Hook(target = aOV.class, method = "cfM(Lcom/bitwig/graphics/SYo;)V", at = At.ENTRY, id = "eq-overlays")
    public static void paint(@This aOV plot, @Arg(0) SYo graphics) { NativeCurves.paint(plot, graphics); }

    // Our graph paints the selected analyzers together in track colors. Suppress only our fresh
    // views' original spectrum paint; ordinary Bitwig device views retain their native rendering.
    @Hook(target = aTs.class, method = "cfM(Lcom/bitwig/graphics/SYo;)V", at = At.REPLACE_CALL,
            callOwner = aTs.class, call = "cfM(Lcom/bitwig/graphics/SYo;[F[Liok;)V", id = "owned-spectrum-paint")
    public static void spectrum(aTs view, SYo graphics, float[] samples, iok[] colors) {
        if (!NativeCurves.owns(view)) view.cfM(graphics, samples, colors);
    }
    @Hook(target = aTs.class, method = "cfM(Lcom/bitwig/graphics/SYo;)V", at = At.REPLACE_CALL,
            callOwner = aTs.class, call = "cfM(Lcom/bitwig/graphics/SYo;LaTo;)V", id = "owned-grouped-spectrum-paint")
    public static void groupedSpectrum(aTs view, SYo graphics, aTo group) {
        if (!NativeCurves.owns(view)) view.cfM(graphics, group);
    }

    @Hook(target = Ljp.class, method = "cfM(Ljava/util/List;)V", at = At.ENTRY, id = "project-connections")
    public static void fields(@This Ljp schema, @Arg(0) List<deN> fields) { ProjectStorage.declare(schema, fields); }

    // Use only the project's schema dispatch. Replacing virtual calls on the shared string
    // descriptor conflicts with Lock States and cannot be composed safely by Patchbay.
    @Hook(target = Ljp.class, method = "FzB(Lcom/bitwig/ramona/core/OLR;I)Ljava/lang/String;", at = At.REPLACE_CALL,
            callOwner = Ljp.class, call = "Hnt(Lcom/bitwig/flt/document/core/master/g2L;I)Ljava/lang/String;", id = "read-connections")
    public static String read(Ljp schema, g2L object, int field) {
        return ProjectStorage.owns(object, field) ? ProjectStorage.value(object) : schema.Hnt(object, field);
    }
    @Hook(target = Ljp.class, method = "cfM(Lcom/bitwig/ramona/core/OLR;ILjava/lang/String;)V", at = At.REPLACE_CALL,
            callOwner = Ljp.class, call = "cfM(Lcom/bitwig/flt/document/core/master/g2L;ILjava/lang/String;)V", id = "edit-connections")
    public static void edit(Ljp schema, g2L object, int field, String value) {
        if (ProjectStorage.owns(object, field)) ProjectStorage.set(object, value, true); else schema.cfM(object, field, value);
    }
    @Hook(target = Ljp.class, method = "Hnt(Lcom/bitwig/ramona/core/OLR;ILjava/lang/String;)V", at = At.REPLACE_CALL,
            callOwner = Ljp.class, call = "MRY(Lcom/bitwig/flt/document/core/master/g2L;ILjava/lang/String;)V", id = "restore-connections")
    public static void restore(Ljp schema, g2L object, int field, String value) {
        if (ProjectStorage.owns(object, field)) ProjectStorage.set(object, value, true); else schema.MRY(object, field, value);
    }
    @Hook(target = Ljp.class, method = "MRY(Lcom/bitwig/ramona/core/OLR;ILjava/lang/String;)V", at = At.REPLACE_CALL,
            callOwner = Ljp.class, call = "Hnt(Lcom/bitwig/flt/document/core/master/g2L;ILjava/lang/String;)V", id = "initialize-connections")
    public static void initialize(Ljp schema, g2L object, int field, String value) {
        if (ProjectStorage.owns(object, field)) ProjectStorage.set(object, value, false); else schema.Hnt(object, field, value);
    }
    @Hook(target = Ljp.class, method = "TMF(Lcom/bitwig/ramona/core/OLR;ILfoz;)V", at = At.REPLACE_CALL,
            callOwner = Ljp.class, call = "IwV(Lcom/bitwig/flt/document/core/master/g2L;ILfoz;)V", id = "observe-connections")
    public static void listen(Ljp schema, g2L object, int field, foz listener) {
        if (ProjectStorage.owns(object, field)) ProjectStorage.listen(object, listener, true); else schema.IwV(object, field, listener);
    }
    @Hook(target = Ljp.class, method = "hUR(Lcom/bitwig/ramona/core/OLR;ILfoz;)V", at = At.REPLACE_CALL,
            callOwner = Ljp.class, call = "UNj(Lcom/bitwig/flt/document/core/master/g2L;ILfoz;)V", id = "unobserve-connections")
    public static void unlisten(Ljp schema, g2L object, int field, foz listener) {
        if (ProjectStorage.owns(object, field)) ProjectStorage.listen(object, listener, false); else schema.UNj(object, field, listener);
    }
}
