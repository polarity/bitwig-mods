package com.bitwig.mods.dettato;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.function.DoubleUnaryOperator;

final class NoteTracks {
    record Note(double start, double end, int key, int velocity) {}
    record Track(String name, int channel, List<Note> notes) {}

    private NoteTracks() {}

    static List<Track> read(Path path) throws IOException {
        List<Track> tracks = new ArrayList<>();
        Track track = null;
        try (var input = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            for (String line; (line = input.readLine()) != null; ) {
                String[] fields = line.split("\t", -1);
                if (fields.length == 3 && fields[0].equals("track")) {
                    String name = new String(Base64.getDecoder().decode(fields[1]), StandardCharsets.UTF_8);
                    int channel = Integer.parseInt(fields[2]) - 1;
                    if (name.isBlank() || (channel != 0 && channel != 9)) throw invalidOutput();
                    track = new Track(name, channel, new ArrayList<>());
                    tracks.add(track);
                } else if (fields.length == 4 && track != null) {
                    double start = Double.parseDouble(fields[0]);
                    double end = Double.parseDouble(fields[1]);
                    int key = Integer.parseInt(fields[2]);
                    int velocity = Integer.parseInt(fields[3]);
                    if (!Double.isFinite(start) || !Double.isFinite(end) || end <= start
                        || key < 0 || key > 127 || velocity < 1 || velocity > 127) throw invalidOutput();
                    track.notes().add(new Note(start, end, key, velocity));
                } else {
                    throw invalidOutput();
                }
            }
        } catch (IllegalArgumentException exception) {
            throw invalidOutput();
        }
        return tracks;
    }

    static List<Track> toBeats(List<Track> tracks, double start, double end, DoubleUnaryOperator secondsAt) {
        double origin = secondsAt.applyAsDouble(start);
        double duration = secondsAt.applyAsDouble(end) - origin;
        List<Track> result = new ArrayList<>();
        for (Track track : tracks) {
            List<Note> notes = new ArrayList<>();
            for (Note note : track.notes()) {
                if (note.end() <= 0 || note.start() >= duration) continue;
                double on = beatAt(note.start(), start, end, origin, duration, secondsAt) - start;
                double off = beatAt(note.end(), start, end, origin, duration, secondsAt) - start;
                if (off > on) notes.add(new Note(on, off, note.key(), note.velocity()));
            }
            if (!notes.isEmpty()) result.add(new Track(track.name(), track.channel(), notes));
        }
        return result;
    }

    private static double beatAt(double seconds, double start, double end, double origin, double duration,
                                 DoubleUnaryOperator secondsAt) {
        if (seconds <= 0) return start;
        if (seconds >= duration) return end;
        double low = start;
        double high = end;
        while (high - low > 1e-8) {
            double middle = low + (high - low) * 0.5;
            if (secondsAt.applyAsDouble(middle) - origin < seconds) low = middle;
            else high = middle;
        }
        return low + (high - low) * 0.5;
    }

    private static IOException invalidOutput() {
        return new IOException("Dettato returned an invalid note file");
    }
}
