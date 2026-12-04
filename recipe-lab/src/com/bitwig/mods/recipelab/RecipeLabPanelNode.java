package com.bitwig.mods.recipelab;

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
import com.bitwig.base.geom.uXa;

/** The native panel node, button and card for the recipe library. */
final class RecipeLabPanelNode extends alO {
    static final String ID = "recipe_lab";
    static final String LABEL = "Recipe Lab";
    // The Panels framework registers manifest SVGs under this native icon name.
    private static final String ICON = "bml-panel-icons/recipe-lab/lab_icon.svg";

    RecipeLabPanelNode() {
        BBg(ID); // Name used in the project's panel choice.
        SQL = ICON;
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
        Card(RecipeLabPanelNode node, aCZ window) {
            beI(node, true); // Apply Bitwig's panel style before initializing the widget.
            I_();
            sCA(LabPanel.create(window));
        }

        @Override public uXa mM_() { return uXa.beI(); }
        @Override public uXa nk_() { return uXa.Gef(); }
        @Override public bac WYl() { return this; }
        @Override public bae vlg() { return bae.BBg; }
    }
}

