package com.bitwig.mods.recipelab;

import bitwig.obf.aCZ; // Window's project view.
import bitwig.obf.aDs; // Project window.
import bitwig.obf.akJ; // Tab group.
import bitwig.obf.alC; // Display profile.
import bitwig.obf.alU; // Browser panel.
import bitwig.obf.alX; // Split layout.
import bitwig.obf.alv; // Layout node.
import bml.panels.Layout;
import bml.panels.LayoutPolicy;
import bml.panels.PanelProvider;
import bml.panels.Panels;

/** Adds an independent tab to each window's side-panel group. */
public final class RecipeLabPanels implements PanelProvider, LayoutPolicy {
    @Override public void declare(Panels panels) {
        // Register the sidebar SVG with the framework's native icon loader.
        panels.bitwigPanel(RecipeLabPanelNode.ID, RecipeLabPanelNode.LABEL, RecipeLabPanelNode.class)
                .icon("lab_icon").scale(false);
        panels.policy(this, false);
    }

    @Override public void layout(Layout layout) {}

    @Override public void arrange(Layout layout) {
        var profile = (alC) layout.profile();
        for (int index = 0; index < profile.y3f(); index++) {
            var tabs = sideTabs(profile.beI(index).byf());
            if (tabs != null && tabs.sCA(RecipeLabPanelNode.ID) == null) {
                tabs.beI(new RecipeLabPanelNode());
            }
        }
    }

    static void toggle(Object widget) {
        if (!(widget instanceof aDs window)) return;
        aCZ view = window.dYz();
        if (view == null) return;
        akJ tabs = sideTabs(view.UIe().byf());
        if (tabs != null && tabs.sCA(RecipeLabPanelNode.ID) instanceof RecipeLabPanelNode node) {
            node.toggle(view);
        }
    }

    private static akJ sideTabs(alv root) {
        if (root instanceof akJ tabs) {
            for (Object panel : tabs.Bqk()) {
                if (panel instanceof alU) return tabs;
            }
        }
        if (root instanceof alX split) {
            akJ right = sideTabs(split.scr());
            return right != null ? right : sideTabs(split.ymo());
        }
        return null;
    }
}

