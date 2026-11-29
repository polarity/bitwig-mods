package com.bitwig.ramona.core;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TimerTask;

import bitwig.obf.arz;
import bitwig.obf.dfD;
import bitwig.obf.dge;
import bitwig.obf.dgR;
import bitwig.obf.diF;
import com.bitwig.base.async.CUe;

/** A native undo manager attached to a bare document, without a host or audio engine. */
public final class ShapeUndoFixture extends ytz {
    private static final String REFERENCE_BUILD = "6.1.7";
    private static final dge SCHEMA = new dge("shape_amounts_undo_fixture", 32000) {};
    private final oey changes = new oey("Shape Amounts test", 0) {
        @Override public void beI(oey context, Set edits, Runnable task) { task.run(); }
    };
    private final ClS context = new ClS(this, true, 1, 1, "Shape Amounts test") {
        @Override public boolean wGt() { return true; }
        @Override public oey af() { return changes; }
        @Override public boolean BBg() { return true; }
        @Override public void ymo() {}
        @Override public void unz() {}
        @Override public CUe getParallelAsyncTaskHandler() { throw new AssertionError("Unexpected parallel task"); }
        @Override public TimerTask beI(Runnable task, long delay) { throw new AssertionError("Unexpected scheduled task"); }
        @Override public void asyncExec(Runnable task) { task.run(); }
        @Override public void runAtEndOfCurrentEvent(Runnable task) { task.run(); }
        @Override public void runAtTheVeryEndOfCurrentEvent(Runnable task) { task.run(); }
        @Override public void runAsNextEvent(Runnable task) { task.run(); }
    };

    @Override public ClS waj() { return context; }
    @Override public dge ni_() { return SCHEMA; }
    @Override public ytz cu_() { return this; }

    public dgR history(Path scratch, arz storage) throws IOException {
        Files.createDirectories(scratch);
        Files.writeString(scratch.resolve("app-version"), REFERENCE_BUILD);
        changes.beI(context);
        // This constructor uses native Undo bookkeeping without spawning the disk writer.
        return new dgR((dfD) null, scratch.toFile(), REFERENCE_BUILD, storage) {
            @Override public ytz beI(dfD schema, File snapshot) { return ShapeUndoFixture.this; }
        };
    }

    public diF undoContext(dgR history) { return history.beI(changes); }
}
