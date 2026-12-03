package com.bitwig.mods.recipelab;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.*;

/** Bounded chooser IPC, independently testable with real child JVMs. */
final class PresetProcess {
    static final int MAX_OUTPUT=65536;
    static final String PREFIX="RECIPE_PRESET=";

    static String argument(Path path) {
        return path==null?"":Base64.getEncoder().encodeToString(path.toString().getBytes(StandardCharsets.UTF_8));
    }
    static Path argumentPath(String encoded) throws IOException {
        try {
            return PresetFiles.path(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(Base64.getDecoder().decode(encoded))).toString());
        } catch(IllegalArgumentException failure){throw new IOException("Invalid preset chooser argument.",failure);}
    }

    static Path choose(List<String> command, Duration timeout) throws Exception {
        if(timeout.isNegative() || timeout.isZero())throw new IllegalArgumentException("Positive chooser timeout required.");
        Process process=new ProcessBuilder(command).redirectErrorStream(true).start();
        var output=new CompletableFuture<byte[]>();
        try {
            process.getOutputStream().close();
            Thread.ofPlatform().daemon(true).name("recipe-preset-output").start(() -> {
                try {
                    byte[] data=process.getInputStream().readNBytes(MAX_OUTPUT+1);
                    if(data.length>MAX_OUTPUT)throw new IOException("Preset chooser output exceeds 64 KiB.");
                    output.complete(data);
                } catch(Exception failure) {
                    output.completeExceptionally(failure);
                    // Stop a flooding child immediately instead of waiting for
                    // the user-interaction timeout with an undrained pipe.
                    process.destroyForcibly();
                }
            });
            if(!process.waitFor(timeout.toMillis(),TimeUnit.MILLISECONDS))throw new IOException("Preset chooser timed out.");
            byte[] data;
            try {data=output.get(5,TimeUnit.SECONDS);}
            catch(ExecutionException failure){throw new IOException("Preset chooser output failed.",failure.getCause());}
            if(process.exitValue()!=0)throw new IOException("Preset chooser exited with code "+process.exitValue()+".");
            return parse(data);
        } finally {
            if(process.isAlive()) {
                process.destroy();
                if(!process.waitFor(200,TimeUnit.MILLISECONDS)) {
                    process.destroyForcibly();
                    process.waitFor(2,TimeUnit.SECONDS);
                }
            }
            process.getInputStream().close();
        }
    }

    static Path parse(byte[] data) throws IOException {
        if(data.length>MAX_OUTPUT)throw new IOException("Preset chooser output exceeds 64 KiB.");
        Path selected=null;
        try {
            String text=StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(data)).toString();
            for(String line:text.lines().toList())if(line.startsWith(PREFIX)) {
                if(selected!=null)throw new IOException("Preset chooser returned multiple selections.");
                byte[] path=Base64.getDecoder().decode(line.substring(PREFIX.length()));
                selected=PresetFiles.path(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(path)).toString());
            }
        } catch(IllegalArgumentException failure){throw new IOException("Invalid preset chooser selection.",failure);}
        return selected;
    }
}
