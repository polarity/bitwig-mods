package com.bitwig.mods.productionlogger;

import bitwig.obf.NKg; // Bottom bar button padding.
import bitwig.obf.aCZ; // Window's project view.
import bitwig.obf.akJ; // Tab group.
import bitwig.obf.alO; // Panel node.
import bitwig.obf.alQ; // Panel metadata.
import bitwig.obf.bac; // Panel widget.
import bitwig.obf.bae; // Panel widget metadata.
import bitwig.obf.dBC; // Toggle button.
import bitwig.obf.dog; // Runnable-backed action.
import bitwig.obf.dom; // Action descriptor.
import bitwig.obf.dxR; // Button action binding.
import bitwig.obf.emV; // Widget style.
import bitwig.obf.zfc; // Bottom bar button color.
import bml.api.Bml;
import com.bitwig.base.geom.uXa;

/** The native panel node, button and card for the project journal. */
final class ProductionLoggerPanelNode extends alO {
    static final String ID = "grid_tutorial_log";
    static final String LABEL = "Production Logger";
    private static final Bml.Mod MOD = Bml.mod("production-logger");

    ProductionLoggerPanelNode() {
        BBg(ID); // Name used in the project's panel choice.
        SQL = MOD.bitwigResource("journal_icon").substring("icons/".length());
        af = LABEL;
        Bqk(false); // Visibility belongs to the tab group.
        I_();
    }

    @Override public String kwH() { return LABEL; }
    @Override public alO PJ3() { return this; }
    @Override public alQ scr() { return alQ.scr; }

    @Override public bac Gef(aCZ window) {
        return new Card(this, window);
    }

    @Override public dBC MgQ(aCZ window) {
        var button = dBC.E2Q();
        button.beI((dxR) dog.beI(new dom(ID + "_sidebar_click") {
            @Override public String Heb() { return "Show " + LABEL; }
        }, (Runnable) () -> toggle(window)));
        button.byf(QDQ());
        button.Gef(zfc.beI());
        button.a_(NKg.beI());
        button.zzi("Show " + LABEL + " Panel");
        button.Heb(true);
        button.beI((emV) button.jm_().iOJ().beI("Borderless"));
        return button;
    }

    void toggle(aCZ window) {
        if (!(BBg(akJ.class) instanceof akJ tabs)) return;
        var choice = tabs.beI(window.yX3());
        if (choice != null) choice.setValue(tabs.Gak() && ID.equals(choice.getValue()) ? "" : ID);
    }

    private static final class Card extends bac {
        Card(ProductionLoggerPanelNode node, aCZ window) {
            beI(node, true); // Apply Bitwig's panel style before initializing the widget.
            I_();
            sCA(JournalPanel.create(window));
        }

        @Override public uXa mM_() { return uXa.beI(); }
        @Override public uXa nk_() { return uXa.Gef(); }
        @Override public bac WYl() { return this; }
        @Override public bae vlg() { return bae.BBg; }
    }
}
