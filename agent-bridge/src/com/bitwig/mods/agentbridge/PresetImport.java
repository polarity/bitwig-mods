package com.bitwig.mods.agentbridge;

import bitwig.obf.Rbf; // native single-file clipboard payload
import com.bitwig.base.async.Pv; // native file insertion completion callback
import com.bitwig.extension.api.project.mixer.DeviceChain;
import com.bitwig.flt.document.api.document.ApiObject;
import com.bitwig.flt.document.core.iface.clipboard.device.DeviceChainInsertionPoint;
import com.bitwig.flt.document.core.master.CmH;
import com.bitwig.flt.document.core.master.device.k3K; // native device chain

import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/** Uses the same file-insertion operation as dropping a preset at the end of a device chain. */
final class PresetImport {
    private PresetImport() {}

    static CompletableFuture<Object> load(CmH document, DeviceChain chain, Path file, Supplier<Object> readBack) {
        if (!(chain instanceof ApiObject wrapper) || !(wrapper.getTarget() instanceof k3K model)) {
            throw Arguments.invalid("Choose a track with a device chain.");
        }
        var target = new DeviceChainInsertionPoint(model, model.XnJ(), null);
        var payload = new Rbf(file.toFile());
        var options = target.unz(payload);
        var insertion = options == null ? null : target.beI(payload, options);
        if (insertion == null) {
            throw new RequestError("preset_refused", "Bitwig refused this preset at the end of the selected device chain.");
        }
        var result = new CompletableFuture<Object>();
        // The native insertion owns the Undo step and can complete asynchronously.
        insertion.Gef(new Pv() {
            @Override public void taskCompleted() {
                try {
                    document.waj().asyncExec(() -> {
                        try {
                            result.complete(readBack.get());
                        } catch (Throwable failure) {
                            result.completeExceptionally(failure);
                        }
                    });
                } catch (Throwable failure) {
                    result.completeExceptionally(failure);
                }
            }

            @Override public void beI(Exception failure) {
                AgentBridge.MOD.log("could not load preset", failure);
                result.completeExceptionally(new RequestError("preset_load_failed", "Bitwig could not load the preset."));
            }
        });
        return result;
    }
}
