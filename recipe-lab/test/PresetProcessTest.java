package com.bitwig.mods.recipelab;

import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;

public final class PresetProcessTest {
    static int checks;
    static void check(boolean value,String label){checks++;if(!value)throw new AssertionError(label);}
    interface Action{void run() throws Exception;}
    static void refuses(Action action) throws Exception {
        try{action.run();throw new AssertionError("Expected IPC refusal");}
        catch(java.io.IOException|IllegalArgumentException expected){checks++;}
    }
    static String response(String path){return PresetProcess.PREFIX+Base64.getEncoder().encodeToString(path.getBytes(StandardCharsets.UTF_8));}
    static List<String> command(String mode,Path pid,Path selected) {
        return List.of(Path.of(System.getProperty("java.home"),"bin",System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java").toString(),"-cp",System.getProperty("java.class.path"),
                PresetProcessTest.class.getName(),"child",mode,pid.toString(),PresetProcess.argument(selected));
    }
    static void stopped(Path pid) throws Exception {
        long id=Long.parseLong(Files.readString(pid));
        check(ProcessHandle.of(id).map(h->!h.isAlive()).orElse(true),"Child process exited");
        Files.delete(pid);
    }
    public static void main(String[] args) throws Exception {
        if(args.length>0 && args[0].equals("child")) {
            Path ready=Path.of(args[2]).resolveSibling("pid-ready.tmp");
            Files.writeString(ready,Long.toString(ProcessHandle.current().pid()));
            Files.move(ready,Path.of(args[2]),StandardCopyOption.ATOMIC_MOVE);
            switch(args[1]) {
                case "select" -> System.out.println(response(PresetProcess.argumentPath(args[3]).toString()));
                case "cancel" -> {}
                case "crash" -> System.exit(7);
                case "malformed" -> System.out.println(PresetProcess.PREFIX+"%invalid%");
                case "duplicate" -> {System.out.println(response(PresetProcess.argumentPath(args[3]).toString()));System.out.println(response(PresetProcess.argumentPath(args[3]).toString()));}
                case "flood" -> {for(int i=0;i<1000;i++)System.out.write(new byte[4096]);System.out.flush();Thread.sleep(60000);}
                case "hang" -> Thread.sleep(60000);
                default -> throw new AssertionError(args[1]);
            }
            return;
        }
        Path root=Files.createTempDirectory("recipe-preset-ipc-"),pid=root.resolve("pid.txt"),selected=root.resolve("Hall mit Größe 日本語.bwpreset");
        try {
            check(PresetProcess.choose(command("select",pid,selected),Duration.ofSeconds(15)).equals(selected),"Unicode path survives real process arguments and IPC");stopped(pid);
            check(PresetProcess.choose(command("cancel",pid,selected),Duration.ofSeconds(15))==null,"Cancel has no selection");stopped(pid);
            for(String mode:List.of("crash","malformed","duplicate")) {
                refuses(() -> PresetProcess.choose(command(mode,pid,selected),Duration.ofSeconds(15)));stopped(pid);
            }
            long start=System.nanoTime();
            refuses(() -> PresetProcess.choose(command("flood",pid,selected),Duration.ofSeconds(15)));stopped(pid);
            check(System.nanoTime()-start<Duration.ofSeconds(8).toNanos(),"Flood refuses before interaction timeout");
            refuses(() -> PresetProcess.choose(command("hang",pid,selected),Duration.ofSeconds(2)));stopped(pid);
            var interrupted=new java.util.concurrent.CompletableFuture<Boolean>();
            var waiter=Thread.ofPlatform().start(() -> {
                try{PresetProcess.choose(command("hang",pid,selected),Duration.ofSeconds(15));interrupted.complete(false);}
                catch(InterruptedException expected){interrupted.complete(true);}
                catch(Exception failure){interrupted.completeExceptionally(failure);}
            });
            long until=System.nanoTime()+Duration.ofSeconds(5).toNanos();
            while(!Files.exists(pid) && System.nanoTime()<until)Thread.sleep(10);
            waiter.interrupt();waiter.join(5000);
            check(!waiter.isAlive() && interrupted.get(),"Interrupted waiter releases chooser process");stopped(pid);
            refuses(() -> PresetProcess.parse((response("relative.bwpreset")).getBytes(StandardCharsets.UTF_8)));
            refuses(() -> PresetProcess.parse((response(root.resolve("wrong.wav").toString())).getBytes(StandardCharsets.UTF_8)));
            refuses(() -> PresetProcess.parse(new byte[]{(byte)0xff}));
            refuses(() -> PresetProcess.parse((PresetProcess.PREFIX+"/w==").getBytes(StandardCharsets.UTF_8)));
            refuses(() -> PresetProcess.parse(new byte[PresetProcess.MAX_OUTPUT+1]));
            byte[] padded=new byte[PresetProcess.MAX_OUTPUT];Arrays.fill(padded,(byte)'x');
            check(PresetProcess.parse(padded)==null,"Exactly 64 KiB bounded diagnostics accepted");
            check(PresetProcess.parse(("diagnostic\r\n"+response(selected.toString())+"\r\n").getBytes(StandardCharsets.UTF_8)).equals(selected),"CRLF and diagnostics");
            refuses(() -> PresetProcess.choose(List.of(root.resolve("missing.exe").toString()),Duration.ofSeconds(1)));
            refuses(() -> PresetProcess.argumentPath("%invalid%"));
        } finally {try(var paths=Files.walk(root)){for(Path p:paths.sorted(Comparator.reverseOrder()).toList())Files.delete(p);}}
        System.out.println("PRESET_PROCESS_TEST_OK checks="+checks);
    }
}
