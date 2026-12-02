package com.bitwig.mods.sampleclusters;

import bitwig.obf.dXM;
import bitwig.obf.dvv;
import bitwig.obf.dwF;
import bitwig.obf.dqN;
import bitwig.obf.dxF;
import bitwig.obf.aEv;
import bml.browser.Panel;
import com.bitwig.base.geom.uXa;
import java.nio.file.Path;

/** Moves the same live browser widget between the dock and one native window. */
final class SampleBrowserHost extends dXM {
    private final SampleMap map;
    private ExpandedWindow window;
    private boolean disposing;
    SampleBrowserHost(Panel panel, Path demo, SampleLibrary library) {
        vNR(); VsA(); I_();
        map = new SampleMap(panel,demo,library);
        map.expandAction = () -> bitwig.obf.drf.EO().asyncExec(this::toggle);
        IvP(map);
        panel.onDispose(() -> { disposing=true; if(window!=null)window.beI(0); });
    }
    private void toggle() {
        if(window!=null) { window.beI(0); return; }
        neH((dwF)map);
        try {
            var app=com.bitwig.flt.app.Hvv.mEL();
            var owner=app==null?null:app.LRq();var tab=owner==null?null:owner.DYQ();
            if(tab==null || !(tab.Anf() instanceof com.bitwig.flt.document.core.iface.bMt project))
                throw new IllegalStateException("No owning project for expanded browser");
            var dialog = new ExpandedWindow(project);
            window=dialog;
            map.expanded=true;
            dialog.open();
        } catch(RuntimeException|LinkageError failure) {
            window=null; map.expanded=false; IvP(map);
            bml.api.Bml.mod("sample-clusters").log("Could not expand the sample browser",failure);
        }
        iL_(); OCx();
    }
    private final class ExpandedWindow extends dvv implements bitwig.obf.aEp {
            private final com.bitwig.flt.document.core.iface.bMt project;
            ExpandedWindow(com.bitwig.flt.document.core.iface.bMt project) {
                this.project=project;
                XhI();
                neH("Sample Clusters");
                BBg((dwF)map);
                af(false); dvk(true); I_();
            }
            void open(){beI(SampleBrowserHost.this,aEv.beI);}
            @Override public com.bitwig.flt.document.core.iface.bMt Anf(){return project;}
            @Override public void lC_(){}
            @Override public void MgQ(){}
            @Override public dxF lz_() { return new dqN(1408,960); }
            @Override public uXa iI_(){return new uXa(wGt(640L),wGt(640L));}
            @Override public boolean Gef(bitwig.obf.eqr event){return map.Gef(event)||super.Gef(event);}
            @Override public void iz_() {
                BBg((dwF)null);
                super.iz_();
                window=null;
                map.expanded=false;
                if(!disposing) { SampleBrowserHost.this.IvP(map); SampleBrowserHost.this.iL_(); SampleBrowserHost.this.OCx(); }
            }
    }
    @Override public void iL_() { if(window==null)map.beI(0,0,rtK(),cBV()); }
    @Override public uXa iI_() { return new uXa(wGt(320L),wGt(480L)); }
    @Override public uXa mM_() { return new uXa(0,0); }
    @Override public uXa nk_() { return new uXa(Long.MAX_VALUE,Long.MAX_VALUE); }
    @Override public boolean iP_(){return true;}
    @Override public boolean iE_(){return true;}
    @Override public boolean Gef(bitwig.obf.eqr event){return map.Gef(event)||super.Gef(event);}
}
