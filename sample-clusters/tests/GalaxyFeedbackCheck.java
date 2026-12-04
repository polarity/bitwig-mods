package com.bitwig.mods.sampleclusters;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

public final class GalaxyFeedbackCheck {
    public static void main(String[] args) {
        feedbackGeneralizesToAnotherFile();
        similarityPreservesReferenceInZoomedView();
        independentlyCorrectedFieldsMatchCombinedFilters();
        namesNeverSupplyClassificationOrPitch();
        nativePredictionsRemainAuthoritative();
    }

    private static void independentlyCorrectedFieldsMatchCombinedFilters() {
        var source = point("Wrong bass.wav", .28f);
        var correction = new SampleFeedback(Galaxy.Kind.DRUMS, Galaxy.Form.LOOP, 2, "PHRYGIAN");
        var library = Galaxy.analyzed(List.of(source), Map.of(source.file(), correction));
        var filters = new Filters(Galaxy.Form.LOOP, Filters.Category.DRUMS, 2, Pitch.Mode.PHRYGIAN);
        check(library.search("", null, filters).matches() == 1, "combined metadata matches all four filters");
        check(library.search("loops drums", null, Filters.ALL).matches() == 1, "combined text search matches");
        check(library.search("one-shots drums", null, Filters.ALL).matches() == 0, "One-shot excludes Loop");
        check(Filters.Category.DRUMS.matches(Galaxy.Kind.KICK), "drum subcategories still match Drums");
        check(library.search("kicks", null, Filters.ALL).matches() == 0, "broad Drums does not assign a subtype");
    }

    private static void feedbackGeneralizesToAnotherFile() {
        var points = new ArrayList<Galaxy.Point>();
        for (int i = 0; i < 8; i++) points.add(point("Bass " + i + ".wav", .22f));
        var corrected = points.getFirst();
        var unheard = point("Unlabeled hit.wav", .24f);
        var distant = point("Distant sound.wav", .85f);
        var original = new Sound.Classifier(points, Map.of());
        var trained = new Sound.Classifier(points, Map.of(corrected.file(), Galaxy.Kind.KICK));
        check(original.classify(unheard.sound()) == Galaxy.Kind.OTHER, "filename Bass supplies no label");
        check(trained.classify(unheard.sound()) == Galaxy.Kind.KICK, "feedback transferred to unheard audio");
        check(trained.classify(distant.sound()) == original.classify(distant.sound()), "distant sound unchanged");
    }

    private static void namesNeverSupplyClassificationOrPitch() {
        var features = point("Neutral.wav", .22f).sound();
        var misleading = Galaxy.indexed(Path.of("Pads/Loops/D Phrygian/Kick D3.wav"), 4, features,
                Galaxy.Form.UNKNOWN, Pitch.decode("1"));
        check(misleading.kind() == Galaxy.Kind.OTHER, "no category from any path component");
        check(misleading.form() == Galaxy.Form.UNKNOWN, "no type from Loop folder");
        check(misleading.pitch().equals(new Pitch(0, null)), "only encoded audio pitch is used");
        var renamed = Galaxy.indexed(Path.of("Snares/One-shots/F# Minor Lead.wav"), 4, features,
                Galaxy.Form.UNKNOWN, Pitch.decode("1"));
        check(renamed.kind() == misleading.kind() && renamed.form() == misleading.form()
                && renamed.pitch().equals(misleading.pitch()), "renaming does not change automatic metadata");
        check(Pitch.decode("0").equals(Pitch.UNKNOWN), "no fabricated key for unknown audio");
    }

    private static void nativePredictionsRemainAuthoritative() {
        var sound = point("Sound.wav", .22f).sound();
        var source = Galaxy.indexed(Path.of("Kicks/Snare Loop D Phrygian.wav"), .4, sound,
                Galaxy.Form.ONE_SHOT, Pitch.UNKNOWN, Galaxy.Kind.PAD);
        var other = point("Manual.wav", .22f);
        var galaxy = Galaxy.analyzed(List.of(source, other), Map.of(other.file(),
                new SampleFeedback(Galaxy.Kind.KICK, null, null, "")));
        check(galaxy.find(source.file()).kind() == Galaxy.Kind.PAD, "native prediction overrides local profiles");
        check(galaxy.find(other.file()).kind() == Galaxy.Kind.KICK, "explicit correction still applies");
        check(Filters.Category.DRUMS.matches(Galaxy.Kind.WOOD), "native percussion is included in Drums");
        check(Filters.Category.FX.matches(Galaxy.Kind.NATURE), "native effects are included in FX");
        var groups = new Galaxy(List.of(point("One.wav", .2f).place(Galaxy.Kind.NATURE,.2,.2),
                point("Two.wav", .3f).place(Galaxy.Kind.WOOD,.3,.3),
                point("Three.wav", .4f).place(Galaxy.Kind.RIDE,.4,.4)));
        check(groups.search("fx", null, Filters.ALL).matches() == 1, "FX query includes native subtypes");
        check(groups.search("percussion", null, Filters.ALL).matches() == 1, "Percussion query includes native subtypes");
        check(groups.search("cymbals", null, Filters.ALL).matches() == 1, "Cymbals query includes native subtypes");
    }

    private static void similarityPreservesReferenceInZoomedView() {
        var view = new Galaxy.View(.42, .61, .004);
        var source = point("Selected.wav", .25f).place(Galaxy.Kind.KICK, .42001, .61399);
        var close = point("Close.wav", .26f);
        var far = point("Far.wav", .50f);
        var library = new Galaxy(List.of(source, close, far));
        var result = library.search("", source, Filters.ALL, view);
        check(result.map().find(source.file()).equals(source), "reference keeps its full position");
        check(result.matches() == 2, "reference is excluded from match count");
        for (var candidate : List.of(close, far)) {
            var displayed = result.map().find(candidate.file());
            check(displayed.x() > view.x() && displayed.x() < view.x() + view.span(), "match x in viewport");
            check(displayed.y() > view.y() && displayed.y() < view.y() + view.span(), "match y in viewport");
        }
        var filtered = library.search("no such sample", source, Filters.ALL, view);
        check(filtered.matches() == 0 && filtered.map().find(source.file()).equals(source),
                "reference remains when filters hide every result");
    }

    private static Galaxy.Point point(String name, float spectrum) {
        var features = ByteBuffer.allocate(38 * Float.BYTES).order(ByteOrder.LITTLE_ENDIAN);
        features.putFloat(0, spectrum);
        features.putFloat(35 * Float.BYTES, .7f);
        return Galaxy.indexed(Path.of(name), .36, Sound.decode(HexFormat.of().formatHex(features.array())),
                Galaxy.Form.ONE_SHOT, null);
    }

    private static void check(boolean passed, String label) {
        if (!passed) throw new AssertionError(label);
    }
}
