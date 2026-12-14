package com.bitwig.mods.recipelab;

import java.io.*;
import java.nio.file.*;
import java.util.*;

public final class PresetIoTest {
    static int checks;
    static void check(boolean value,String label){checks++;if(!value)throw new AssertionError(label);}
    interface Action{void run() throws Exception;}
    static void refuses(Action action) throws Exception {
        try{action.run();throw new AssertionError("Expected refusal");}
        catch(IOException|IllegalArgumentException expected){checks++;}
    }
    public static void main(String[] args) throws Exception {
        Path root=Files.createTempDirectory("recipe-preset-io-");
        try {
            Path input=root.resolve("Hall mit Größe 日本語.BWPRESET"),renders=root.resolve("renders"),copy=root.resolve("partial.bwpreset");
            check(PresetFiles.path(input.toString()).equals(input),"Unicode and uppercase extension");
            Files.write(input,new byte[(int)PresetFiles.MAX_BYTES]);
            Path maximum=PresetFiles.stage(input,renders);
            check(Files.size(maximum)==PresetFiles.MAX_BYTES,"Exactly 16 MiB accepted");
            try(var file=new RandomAccessFile(input.toFile(),"rw")){file.setLength(PresetFiles.MAX_BYTES+1);}
            refuses(() -> PresetFiles.stage(input,renders));
            refuses(() -> PresetFiles.stage(root,renders));
            try(var paths=Files.list(renders)){check(paths.count()==1,"Rejected size creates no copy");}
            PresetFiles.Sink sink=p -> Files.newOutputStream(p,StandardOpenOption.CREATE_NEW);
            // Deterministic streams model a file shrinking/growing after the stat.
            refuses(() -> PresetFiles.copy(new ByteArrayInputStream(new byte[0]),copy,sink));
            check(!Files.exists(copy),"Shrunk file leaves no empty copy");
            refuses(() -> PresetFiles.copy(new ByteArrayInputStream(new byte[(int)PresetFiles.MAX_BYTES+1]),copy,sink));
            check(!Files.exists(copy),"Growing file leaves no partial copy");
            refuses(() -> PresetFiles.copy(new InputStream(){public int read() throws IOException{throw new IOException("read failure");}},copy,sink));
            check(!Files.exists(copy),"Read error leaves no copy");
            var bytes=new ByteArrayInputStream(new byte[]{1,2,3});
            refuses(() -> PresetFiles.copy(bytes,copy,p -> {
                var target=Files.newOutputStream(p,StandardOpenOption.CREATE_NEW);
                return new OutputStream(){
                    public void write(int b) throws IOException{target.write(b);throw new IOException("disk full");}
                    public void close() throws IOException{target.close();}
                };
            }));
            check(!Files.exists(copy),"Partial write cleaned up");
            Files.writeString(copy,"existing");
            refuses(() -> PresetFiles.copy(new ByteArrayInputStream(new byte[]{4}),copy,sink));
            check(Files.readString(copy).equals("existing"),"CREATE_NEW collision never removes existing file");
            Files.delete(copy);
            refuses(() -> PresetFiles.copy(new ByteArrayInputStream(new byte[]{4}),copy,p -> {
                var target=Files.newOutputStream(p,StandardOpenOption.CREATE_NEW);
                return new FilterOutputStream(target){public void close() throws IOException{super.close();throw new IOException("flush failure");}};
            }));
            check(!Files.exists(copy),"Close failure cleaned up");
            var fx=new PresetPolicy.Device(true,true);
            check(PresetPolicy.validate(false,Collections.nCopies(64,fx))==64,"64 FX accepted");
            refuses(() -> PresetPolicy.validate(false,Collections.nCopies(65,fx)));
            refuses(() -> PresetPolicy.validate(false,List.of()));
            refuses(() -> PresetPolicy.validate(true,List.of(fx)));
            refuses(() -> PresetPolicy.validate(false,List.of(fx,new PresetPolicy.Device(false,true))));
            refuses(() -> PresetPolicy.validate(false,List.of(fx,new PresetPolicy.Device(true,false))));
        } finally {
            try(var paths=Files.walk(root)){for(Path p:paths.sorted(Comparator.reverseOrder()).toList())Files.delete(p);}
        }
        System.out.println("PRESET_IO_TEST_OK checks="+checks);
    }
}
