package com.bitwig.mods.shapeamounts;

import bitwig.obf.dBz; // native button
import bitwig.obf.dXL; // vertical Inspector group
import bitwig.obf.dpb; // replaceable single child
import bitwig.obf.dwF; // widget
import bitwig.obf.dwy; // text label
import bitwig.obf.ssE; // native modulation source
import bml.api.At;
import bml.api.Bml;
import bml.api.Hook;
import com.bitwig.flt.document.core.master.CmH; // project document
import com.bitwig.flt.widget.core.device.Mpr; // stock source header and mapping handle
import com.bitwig.flt.widget.core.device.pls; // stock by-source Inspector row

public final class ShapeAmounts {
    private static final Bml.Mod MOD = Bml.mod("shape-amounts");

    private ShapeAmounts() {}

    // The by-source pane builds these rows directly, outside the Inspector framework's block builder.
    @Hook(id = "shape-source-header", target = pls.class, method = "Gef(LssE;)V", at = At.REPLACE_CALL,
            callOwner = pls.class, call = "unz(LssE;)LdwF;")
    public static dwF sourceHeader(pls row, ssE source) {
        dwF header = Mpr.beI(source);
        try {
            if (!(source.BBg(CmH.class) instanceof CmH document)) return header;
            var slot = dpb.Lak();
            var button = dBz.beI("Shape Amounts", () -> toggle(source, document, slot));
            button.zzi("Edit this source's existing modulation amounts with a curve");
            var group = dXL.unz(2);
            group.IvP(button);
            group.IvP(slot);
            // Attach the original header last so the stock widget can be returned if setup fails.
            var result = dXL.unz(3);
            result.IvP(header);
            result.IvP(group);
            return result;
        } catch (RuntimeException | LinkageError | AssertionError failure) {
            log("could not add to the modulation source row", failure);
            return header;
        }
    }

    private static void toggle(ssE source, CmH document, dpb slot) {
        if (slot.jF_() != null) {
            slot.dvk(null);
            return;
        }
        try {
            var targets = MappingAmounts.capture(source);
            if (targets == null || targets.size() == 0) {
                slot.dvk(dwy.LYs(targets == null ? "The target amounts are unavailable." : "No mapped target amounts."));
                return;
            }
            slot.dvk(new ShapeEditor(document, targets).build());
        } catch (RuntimeException | LinkageError | AssertionError failure) {
            log("could not open the amount editor", failure);
            slot.dvk(dwy.LYs("Shape Amounts is unavailable."));
        }
    }

    static void log(String message, Throwable failure) { MOD.log(message, failure); }
}
