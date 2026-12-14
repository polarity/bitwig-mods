package com.bitwig.mods.recipelab;

import bml.actions.ActionProvider;
import bml.actions.Actions;

public final class RecipeLabActions implements ActionProvider {
    @Override public void declare(Actions actions) {
        actions.category("recipe_lab", "Recipe Lab");
        actions.action("recipe_lab_show", "Show Recipe Lab").category("recipe_lab")
                .onRun(context -> RecipeLabPanels.toggle(context.widget()));
    }
}
