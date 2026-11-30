package com.bitwig.mods.productionlogger;

import bml.actions.ActionProvider;
import bml.actions.Actions;

public final class ProductionLoggerActions implements ActionProvider {
    // Keep the existing action IDs so assigned shortcuts survive the rename.
    @Override public void declare(Actions actions) {
        actions.category("grid_tutorial_log", ProductionLoggerPanelNode.LABEL);
        actions.action("grid_tutorial_log_show_tutorial_log", "Show Production Logger")
                .category("grid_tutorial_log").onRun(context -> ProductionLoggerPanels.toggle(context.widget()));
        actions.action("grid_tutorial_log_start", "Start Production Logger")
                .category("grid_tutorial_log").onRun(context -> ProductionLogger.start());
        actions.action("grid_tutorial_log_stop", "Stop Production Logger")
                .category("grid_tutorial_log").onRun(context -> ProductionLogger.stop());
        actions.action("grid_tutorial_log_marker", "Add Production Marker")
                .category("grid_tutorial_log").onRun(context -> ProductionLogger.marker());
    }
}
