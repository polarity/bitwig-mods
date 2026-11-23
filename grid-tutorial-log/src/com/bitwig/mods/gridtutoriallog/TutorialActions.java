package com.bitwig.mods.gridtutoriallog;

import bml.actions.ActionProvider;
import bml.actions.Actions;

public final class TutorialActions implements ActionProvider {
    @Override public void declare(Actions actions) {
        actions.category("grid_tutorial_log", TutorialPanelNode.LABEL);
        actions.action("grid_tutorial_log_show_tutorial_log", "Show Tutorial Log")
                .category("grid_tutorial_log").onRun(context -> TutorialPanels.toggle(context.widget()));
        actions.action("grid_tutorial_log_start", "Start Tutorial Log")
                .category("grid_tutorial_log").onRun(context -> GridTutorialLog.start());
        actions.action("grid_tutorial_log_stop", "Stop Tutorial Log")
                .category("grid_tutorial_log").onRun(context -> GridTutorialLog.stop());
        actions.action("grid_tutorial_log_marker", "Add Tutorial Marker")
                .category("grid_tutorial_log").onRun(context -> GridTutorialLog.marker());
    }
}
