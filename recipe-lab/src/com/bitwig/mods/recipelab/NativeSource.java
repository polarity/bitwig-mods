package com.bitwig.mods.recipelab;

import bitwig.obf.PiT;
import bitwig.obf.poA;
import com.bitwig.extension.api.project.timeline.Clip;
import com.bitwig.extension.api.project.timeline.InstrumentNote;
import com.bitwig.extension.api.project.timeline.AudioNote;
import com.bitwig.flt.document.api.document.ApiObject;
import com.bitwig.flt.document.api.document.ApiTrack;
import com.bitwig.flt.document.core.master.device.sgH;
import java.util.ArrayList;
import java.util.List;

/** Read-only source fingerprints shared by preparation and printed-mode verification. */
final class NativeSource {
    static List<sgH> devices(PiT source) {
        var result = new ArrayList<sgH>();
        for (int i = 0; i < source.YQe().XnJ(); i++) result.add(source.YQe().ymo(i));
        return result;
    }
    static List<String> stamps(NativeSelection.Source source, RecipePlan plan) {
        var result = new ArrayList<String>();
        for (Object event : new ApiTrack(source.track()).clipTimeline().getEvents()) if (event instanceof Clip clip && clip.getTime() < plan.end() && clip.getTime() + clip.getDuration() > plan.start()) {
            var model = ((ApiObject) clip).getTarget();
            var text = new StringBuilder().append(System.identityHashCode(model)).append(':').append(clip.getTime()).append(':').append(clip.getDuration()).append(':').append(clip.isMuted())
                    .append(':').append(clip.getPlayStartOffset()).append(':').append(clip.isLoopEnabled()).append(':').append(clip.getLoopStart()).append(':').append(clip.getLoopDuration());
            for (Object note : clip.getContent().getEventTimeline().getEvents()) if (note instanceof InstrumentNote n)
                text.append('|').append(n.getTime()).append(',').append(n.getDuration()).append(',').append(n.getKey()).append(',').append(n.getOnVelocity()).append(',').append(n.isMuted());
            for (Object eventNote : clip.getContent().getEventTimeline().getEvents()) if (eventNote instanceof AudioNote audio) {
                text.append("|audio:").append(audio.getTime()).append(',').append(audio.getDuration()).append(',').append(audio.isMuted())
                        .append(',').append(audio.getAudioFile()).append(',').append(audio.getWarpMode());
                if (((ApiObject) audio).getTarget() instanceof poA nativeAudio)
                    text.append(',').append(nativeAudio.odI()).append(',').append(nativeAudio.gNZ());
                var markers = audio.getWarpEvents();
                for (int i = 0; i < markers.getWarpMarkerCount(); i++) {
                    var marker = markers.getWarpMarkerAt(i);
                    text.append(';').append(marker.getBeatTime()).append(',').append(marker.getSeconds());
                }
            }
            result.add(text.toString());
        }
        return List.copyOf(result);
    }
}
