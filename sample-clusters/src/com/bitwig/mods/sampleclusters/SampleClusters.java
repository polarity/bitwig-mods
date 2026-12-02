package com.bitwig.mods.sampleclusters;

import bml.api.Bml;
import bml.browser.Browser;
import bml.browser.BrowserProvider;

public final class SampleClusters implements BrowserProvider {
    @Override
    public void declare(Browser browser) {
        var mod = Bml.mod("sample-clusters");
        var library = new SampleLibrary(mod);
        var demo = mod.resource("demo");
        browser.view("map", "Sample Clusters").content(panel -> new SampleBrowserHost(panel, demo, library));
    }
}
