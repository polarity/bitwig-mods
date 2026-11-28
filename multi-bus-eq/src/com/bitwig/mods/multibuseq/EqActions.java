package com.bitwig.mods.multibuseq;

import bml.actions.ActionProvider;
import bml.actions.Actions;

public final class EqActions implements ActionProvider {
    @Override public void declare(Actions actions) {
        actions.action("multi_bus_eq_show", "Show Multi Bus EQ").category("panel_management").onRun(MultiBusEq::show);
    }
}
