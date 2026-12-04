package com.bitwig.mods.sampleclusters;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** Host-independent behavioral checks for the FigCraft implementation. */
public final class SampleBrowserCheck {
    private static int assertions;
    public static void main(String[] args) throws Exception {
        measuredFactsAndFilters(); tableStateAndSorting(); packConstraintsAndLocks();
        measuredWaveform();
        System.out.println("SAMPLE_BROWSER_CHECK_OK assertions="+assertions);
    }
    private static Galaxy.Point point(String name,Galaxy.Kind kind,int root,double seconds) {
        return new Galaxy.Point(Path.of("/library/"+name),name,kind,.5,.5,null,Galaxy.Form.ONE_SHOT,
                new Pitch(root,null),true,false,0,SampleFacts.decode("length="+seconds+";rate=48000;channels=2;size=48000"));
    }
    private static void measuredFactsAndFilters() {
        var point=point("a.wav",Galaxy.Kind.KICK,0,2.25);
        check(SampleColumns.duration(point)==2.25,"exact duration available without feature vectors");
        check(new Filters(null,null,null,null,2,3).matches(point),"duration range matches measured data");
        check(!new Filters(null,null,null,null,0,2).matches(point),"duration range excludes longer file");
        check(new Filters(null,null,null,null,2,3).count()==1,"range contributes one filter");
        var moved=point.place(Galaxy.Kind.BASS,.1,.2);
        check(moved.facts()==point.facts(),"projection preserves measured facts");
        check(new SampleFeedback(Galaxy.Kind.BASS,null,null,"").apply(point).facts()==point.facts(),"correction preserves facts");
        check(SampleFacts.decode("peak=NaN;rate=48000;wave=0.1,0.5,1").get("peak")==null,"nonfinite facts stay missing");
        check(SampleFacts.decode("wave=0.1,0.5,1").waveform().length==3,"measured envelope retained");
        var columns=new SampleColumns(new HashMap<>());
        check(columns.display(SampleColumns.Column.NOTE,point.withFacts(SampleFacts.decode("note=60")),null).equals("C3"),"measured MIDI note includes octave");
        check(columns.display(SampleColumns.Column.NOTE,point.withFacts(SampleFacts.decode("note=61")),null).equals("C"),"corrected pitch overrides incompatible measured octave");
        check(Filters.Category.TONAL.matches(Galaxy.Kind.LEAD)&&Filters.Category.TEXTURES.matches(Galaxy.Kind.PAD),"sidebar category groups use acoustic labels");
    }
    private static void tableStateAndSorting() {
        var state=new HashMap<String,Object>();var columns=new SampleColumns(state);
        var a=point("a.wav",Galaxy.Kind.KICK,0,10);var b=point("b.wav",Galaxy.Kind.KICK,0,2);
        var missing=Galaxy.indexed(Path.of("/missing.wav"),1);
        columns.sortBy(SampleColumns.Column.LENGTH);
        check(columns.sorted(List.of(a,missing,b),null).equals(List.of(b,a,missing)),"numeric ascending, missing last");
        columns.sortBy(SampleColumns.Column.LENGTH);
        check(columns.sorted(List.of(b,missing,a),null).equals(List.of(a,b,missing)),"numeric descending, missing still last");
        columns.enterSimilar();check(columns.sort==SampleColumns.Column.SIMILARITY && columns.descending,"similarity initially descending");
        columns.sortBy(SampleColumns.Column.NAME);
        var savedDuringSimilar=new SampleColumns(state);
        check(savedDuringSimilar.sort==SampleColumns.Column.LENGTH&&savedDuringSimilar.descending,"similar-mode edits persist the browse sort for reopening");
        columns.exitSimilar();
        check(columns.sort==SampleColumns.Column.LENGTH && columns.descending,"exiting restores browse sort");
        columns.favorite(a);columns.widths.put(SampleColumns.Column.NAME,400);columns.visible.add(SampleColumns.Column.RMS);columns.save();
        var restored=new SampleColumns(state);
        check(restored.favorites.contains(a.file().toString()),"favorites restored");
        check(restored.width(SampleColumns.Column.NAME)==400 && restored.visible.contains(SampleColumns.Column.RMS),"widths and visibility restored");
        var defaultState=new HashMap<String,Object>();new SampleColumns(defaultState).save();
        check(new SampleColumns(defaultState).width(SampleColumns.Column.FAVORITE)==40,"default favorite width survives persistence");
        check(java.util.Arrays.stream(SampleColumns.Column.values()).map(c->c.label).distinct().count()==SampleColumns.Column.values().length,"column chooser labels are unambiguous");
        var featureA=java.nio.ByteBuffer.allocate(38*4).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        var featureB=java.nio.ByteBuffer.allocate(38*4).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        for(int i=0;i<38;i++){featureA.putFloat(0);featureB.putFloat(i==34?.01f:0);}
        var anchor=new Galaxy.Point(a.file(),a.name(),a.kind(),.5,.5,Sound.decodeNative(java.util.HexFormat.of().formatHex(featureA.array())),a.form(),a.pitch(),true,false,0);
        var near=new Galaxy.Point(b.file(),b.name(),b.kind(),.5,.5,Sound.decodeNative(java.util.HexFormat.of().formatHex(featureB.array())),b.form(),b.pitch(),true,false,0);
        check(!columns.display(SampleColumns.Column.SIMILARITY,near,anchor).equals("100.0%")&&columns.display(SampleColumns.Column.SIMILARITY,anchor,anchor).equals("100.0%"),"nearby measured vectors do not all round to identical scores");
        var legacy=new Galaxy.Point(b.file(),b.name(),b.kind(),.5,.5,Sound.decode(java.util.HexFormat.of().formatHex(featureA.array())),b.form(),b.pitch(),true,false,0);
        check(columns.display(SampleColumns.Column.SIMILARITY,legacy,anchor).equals("—"),"incompatible feature schemas have missing similarity");
        check(columns.display(SampleColumns.Column.PEAK,a,null).equals("—"),"unavailable measurement shown honestly");
        check(columns.value(SampleColumns.Column.LENGTH,a,null).equals(10.0),"length numeric value");
        check(columns.display(SampleColumns.Column.RATE,a,null).equals("48.0 kHz"),"measured sample rate");
    }
    private static void packConstraintsAndLocks() {
        var library=new ArrayList<Galaxy.Point>();
        for(var role:SamplePack.ROLES)for(int i=0;i<8;i++)library.add(point(role.label().replace(" / ","-")+i+".wav",role.category().kind,0,.4));
        var pack=new SamplePack();pack.generate(library,SamplePack.Mode.GENERATE,new Random(1));
        check(pack.slots.size()==14,"balanced fourteen slots");
        check(pack.slots.stream().allMatch(s->s.point!=null),"all eligible slots filled");
        check(pack.slots.stream().map(s->s.point.file()).distinct().count()==14,"duplicates avoided");
        check(pack.slots.stream().filter(s->s.note>=0).map(s->s.note).toList().equals(List.of(36,37,38,39,40,41,42,43)),"displayed pad mapping");
        var kick=pack.slots.getFirst();kick.keep=true;var kept=kick.point;
        for(var mode:SamplePack.Mode.values()){pack.generate(library,mode,new Random(2));check(kick.point==kept,"kept slot survives "+mode);}
        pack.recipe.root=1;pack.generate(library,SamplePack.Mode.RANDOM,new Random(3));
        check(pack.slots.stream().filter(s->s.role.tonal()).allMatch(s->s.point==null&&!s.reason.isBlank()),"missing tonal matches explain constraint");
        check(pack.slots.stream().filter(s->s.note>=0).allMatch(s->s.point!=null),"root constraint applies only to tonal roles");
        pack.recipe.source=Path.of("/elsewhere");pack.generate(library,SamplePack.Mode.RANDOM,new Random(4));
        check(kick.point==kept,"keep survives incompatible recipe constraints");
        check(pack.slots.stream().filter(s->!s.keep).allMatch(s->s.point==null),"source excludes unrelated roots");
        var draft=pack.recipe.copy();draft.counts[0]=4;check(pack.recipe.counts[0]==1,"recipe draft independent");
        pack.recipe.counts[0]=0;pack.generate(library,SamplePack.Mode.GENERATE,new Random(6));
        check(pack.slots.getFirst().point==kept && pack.slots.getFirst().keep,"kept slot survives reduced recipe count");
        var misleading=point("Kick Drum.wav",Galaxy.Kind.PAD,0,.1);
        var clean=new SamplePack();clean.generate(List.of(misleading),SamplePack.Mode.RANDOM,new Random(1));
        check(clean.slots.getFirst().point==null,"filename cannot supply role labels");
        check(clean.slots.stream().filter(s->s.role.category()==Filters.Category.PADS).allMatch(s->s.point==misleading),"audio category drives role");
        var aif=point("texture.AIF",Galaxy.Kind.PAD,0,1);
        clean.recipe.extension="aiff";clean.generate(List.of(aif),SamplePack.Mode.GENERATE,new Random(1));
        check(clean.slots.stream().filter(s->s.role.category()==Filters.Category.PADS).allMatch(s->s.point==aif),"AIFF format includes the AIF extension alias");
        check(new SampleColumns(new HashMap<>()).display(SampleColumns.Column.EXTENSION,aif,null).equals("AIFF"),"format column canonicalizes AIFF aliases");
        var maximum=new SamplePack();
        java.util.Arrays.fill(maximum.recipe.counts,16);maximum.reconcile();
        check(maximum.slots.stream().filter(s->s.note>=0).allMatch(s->s.note<=127),"large recipes stay inside MIDI pad range");
        var lastDrum=maximum.slots.stream().filter(s->s.note>=0).reduce((a,b)->b).orElseThrow();lastDrum.keep=true;
        maximum.reconcile();
        check(maximum.slots.contains(lastDrum),"MIDI capacity reservation preserves later kept slots");
    }
    private static void measuredWaveform() throws Exception {
        var path=java.nio.file.Files.createTempFile("sample-clusters-wave-", ".wav");
        try {
            var format=new javax.sound.sampled.AudioFormat(48000,16,1,true,false);
            byte[] data=new byte[4800*2];
            for(int i=0;i<4800;i++){int sample=(int)Math.round(16384*Math.sin(i*Math.PI*2*1000/48000));data[i*2]=(byte)sample;data[i*2+1]=(byte)(sample>>8);}
            try(var stream=new javax.sound.sampled.AudioInputStream(new java.io.ByteArrayInputStream(data),format,4800)){
                javax.sound.sampled.AudioSystem.write(stream,javax.sound.sampled.AudioFileFormat.Type.WAVE,path.toFile());
            }
            var audio=SampleAudio.read(path);
            check(audio.error().isEmpty() && audio.peaks().length==768,"real PCM waveform decoded");
            check(Math.abs(audio.seconds()-.1)<1e-8 && audio.rate()==48000 && audio.bits()==16,"waveform metadata measured");
            check(Math.abs(audio.peakDb()+6.0206)<.01 && Math.abs(audio.rmsDb()+9.0309)<.02,"waveform levels measured");
            java.nio.file.Files.writeString(path,"not audio");
            check(!SampleAudio.read(path).error().isBlank(),"unsupported audio explicitly reported");
        } finally {java.nio.file.Files.deleteIfExists(path);}
    }
    private static void check(boolean value,String label){assertions++;if(!value)throw new AssertionError(label);}
}
