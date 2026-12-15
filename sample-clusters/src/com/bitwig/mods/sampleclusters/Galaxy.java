package com.bitwig.mods.sampleclusters;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.regex.Pattern;

final class Galaxy {
    enum Kind {
        KICK("Kick", .19, .71), SNARE("Snare", .37, .49), HAT("Hat", .24, .20), CYMBAL("Cymbal", .47, .16),
        BASS("Bass", .48, .82), LEAD("Lead", .72, .52), PAD("Pad", .80, .81), FX("FX", .77, .25),
        PERCUSSION("Percussion", .17, .45), LOOP("Loop", .59, .42), CLAP("Clap", .28, .38),
        OTHER("Other", .52, .62), DRUMS("Drums", .30, .51),
        BONGO("Bongos & Congas", .17, .45), CRASH("Cymbal Crashes", .47, .16),
        RIDE("Cymbal Rides", .47, .16), METAL("Metal Hits", .17, .45),
        SNAP("Snips & Snaps", .28, .38), TOM("Toms", .17, .45),
        GUIRO("Vibraslap & Guiro", .17, .45), SCRATCH("Vinyl Scratches", .77, .25),
        WOOD("Wood Hits", .17, .45), ZAP("Zaps & Blips", .77, .25),
        HIGH_KEY("Blips & HighKeys", .72, .52), STAB("Stabs & Orch. Hits", .72, .52),
        BELL("Triangles & Bells", .72, .52), VOICE("Voice & Acapella", .80, .81),
        BREAK("Breaks & Smashes", .77, .25), CRACK("Cracks & Rustle", .77, .25),
        EXPLOSION("Explosions & Shots", .77, .25), NATURE("Nature & Atmospheric", .77, .25),
        NOISE("Noise & Distortion", .77, .25), SWEEP("Sweeps & Lasers", .77, .25),
        WHOOSH("Whooshes & Whips", .77, .25);

        final String label;
        final double x;
        final double y;

        Kind(String label, double x, double y) {
            this.label = label;
            this.x = x;
            this.y = y;
        }
    }

    enum Form {
        UNKNOWN("Uncertain"), ONE_SHOT("One-shot"), LOOP("Loop");

        final String label;

        Form(String label) { this.label = label; }

        static Form decode(String encoded) {
            return switch (encoded) {
                case "" -> null;
                case "0" -> UNKNOWN;
                case "1" -> ONE_SHOT;
                case "2" -> LOOP;
                default -> throw new IllegalArgumentException("Invalid sample form");
            };
        }

    }

    record Point(Path file, String name, Kind kind, double x, double y, Sound sound, Form form, Pitch pitch,
                 boolean formAnalyzed, boolean nativeAnalyzed, long order, SampleFacts facts) {
        Point(Path file, String name, Kind kind, double x, double y, Sound sound, Form form, Pitch pitch,
              boolean formAnalyzed, boolean nativeAnalyzed, long order) {
            this(file,name,kind,x,y,sound,form,pitch,formAnalyzed,nativeAnalyzed,order,SampleFacts.EMPTY);
        }
        Point place(Kind nextKind, double nextX, double nextY) {
            return new Point(file, name, nextKind, nextX, nextY, sound, form, pitch, formAnalyzed, nativeAnalyzed, order, facts);
        }
        Point withFacts(SampleFacts next) { return new Point(file,name,kind,x,y,sound,form,pitch,formAnalyzed,nativeAnalyzed,order,next); }

        String formLabel() {
            return form == null ? "" : formAnalyzed ? form.label : "Likely " + form.label.toLowerCase(Locale.ROOT);
        }
    }

    record Search(Galaxy map, int matches) {}
    private record Match(Point point, double distance) {}
    private static final int NEIGHBORS = 96;
    private static final double GOLDEN_ANGLE = Math.PI * (3 - Math.sqrt(5));

    record View(double x, double y, double span) {
        static final View FIT = new View(0, 0, 1);
        private static final double MIN_SPAN = 1.0 / (1 << 22);

        View zoom(double anchorX, double anchorY, double factor) {
            double next = Math.clamp(span / factor, MIN_SPAN, 1);
            return bounded(x + anchorX * (span - next), y + anchorY * (span - next), next);
        }

        View pan(double dx, double dy) {
            return bounded(x + dx * span, y + dy * span, span);
        }

        View centerOn(Point point) {
            double next = Math.min(span, .22);
            return bounded(point.x - next / 2, point.y - next / 2, next);
        }

        private static View bounded(double x, double y, double span) {
            return new View(Math.clamp(x, 0, 1 - span), Math.clamp(y, 0, 1 - span), span);
        }
    }

    private static final Pattern FORM_FILTER = Pattern.compile("^(one[ -]?shots?|loops?|uncertain)(?:\\s+|$)");
    private static final Map<String, Kind> CATEGORY_TERMS = Map.ofEntries(
            Map.entry("kick", Kind.KICK), Map.entry("kicks", Kind.KICK), Map.entry("bd", Kind.KICK),
            Map.entry("snare", Kind.SNARE), Map.entry("snares", Kind.SNARE), Map.entry("sd", Kind.SNARE),
            Map.entry("clap", Kind.CLAP), Map.entry("claps", Kind.CLAP),
            Map.entry("hat", Kind.HAT), Map.entry("hats", Kind.HAT), Map.entry("hihat", Kind.HAT),
            Map.entry("hihats", Kind.HAT), Map.entry("hh", Kind.HAT),
            Map.entry("cymbal", Kind.CYMBAL), Map.entry("cymbals", Kind.CYMBAL), Map.entry("crash", Kind.CYMBAL),
            Map.entry("ride", Kind.CYMBAL), Map.entry("shaker", Kind.HAT), Map.entry("shakers", Kind.HAT),
            Map.entry("bass", Kind.BASS), Map.entry("sub", Kind.BASS),
            Map.entry("lead", Kind.LEAD), Map.entry("leads", Kind.LEAD), Map.entry("pad", Kind.PAD),
            Map.entry("pads", Kind.PAD), Map.entry("fx", Kind.FX), Map.entry("sfx", Kind.FX),
            Map.entry("foley", Kind.FX), Map.entry("riser", Kind.FX), Map.entry("percussion", Kind.PERCUSSION),
            Map.entry("perc", Kind.PERCUSSION), Map.entry("tom", Kind.PERCUSSION),
            Map.entry("loop", Kind.LOOP), Map.entry("loops", Kind.LOOP), Map.entry("break", Kind.LOOP),
            Map.entry("breaks", Kind.LOOP));

    static final Galaxy EMPTY = new Galaxy(List.of());
    private final Node root;
    private final List<Point> points;
    private final Map<Path, Point> byFile;
    private final long analyzed;
    private final long examined;
    private final long pitchesExamined;

    Galaxy(List<Point> points) {
        this.points = List.copyOf(points);
        var files = new java.util.HashMap<Path, Point>(Math.max(16, points.size() * 4 / 3 + 1));
        for (Point point : this.points) files.putIfAbsent(point.file, point); // first match, as before
        byFile = files;
        analyzed = points.stream().filter(point -> point.sound != null).count();
        examined = points.stream().filter(Point::formAnalyzed).count();
        pitchesExamined = points.stream().filter(point -> point.pitch != null).count();
        root = points.isEmpty() ? null : new Node(points, 0, 0, 1, 0);
    }

    boolean isEmpty() { return root == null; }
    int size() { return points.size(); }
    List<Point> allPoints() { return points; }
    long analyzed() { return analyzed; }
    long examined() { return examined; }
    long pitchesExamined() { return pitchesExamined; }

    Point find(Path file) {
        return byFile.get(file);
    }

    static Galaxy analyzed(List<Point> points) {
        return analyzed(points, Map.of());
    }

    static Galaxy analyzed(List<Point> points, Map<Path, SampleFeedback> feedback) {
        if (points.stream().noneMatch(point -> point.sound != null)) return new Galaxy(points);
        var training = new java.util.HashMap<Path, Kind>();
        feedback.forEach((file, correction) -> {
            if (correction.category() != null) training.put(file, correction.category());
        });
        var classifier = new Sound.Classifier(points, training);
        var projection = new SoundMap(points);
        var mapped = new ArrayList<Point>(points.size());
        for (Point point : points) {
            if (point.sound == null) {
                mapped.add(point.place(point.kind, point.x, .95 + .045 * point.y));
                continue;
            }
            Kind category = point.nativeAnalyzed ? point.kind : classifier.classify(point.sound);
            var position = projection.position(point.sound, point.order);
            var predicted = point.place(category, position.x(), position.y());
            var correction = feedback.get(point.file);
            mapped.add(correction == null ? predicted : correction.apply(predicted));
        }
        return new Galaxy(mapped);
    }

    Search search(String query, Point source, Filters filters) {
        return search(query, source, filters, View.FIT);
    }

    Galaxy layout(MapLayout layout) {
        if (layout.cloud()) return this;
        return new Galaxy(points.stream().map(point -> {
            var position = layout.position(point.sound);
            return point.place(point.kind, position.x(), position.y());
        }).toList());
    }

    Search search(String query, Point source, Filters filters, View similarityRegion) {
        return search(query, source, filters, similarityRegion, true);
    }

    Search search(String query, Point source, Filters filters, View similarityRegion, boolean arrangeSimilar) {
        String text = query.strip().toLowerCase(Locale.ROOT);
        Form form = null;
        var type = FORM_FILTER.matcher(text);
        if (type.find()) {
            form = switch (type.group(1)) {
                case "loop", "loops" -> Form.LOOP;
                case "uncertain" -> Form.UNKNOWN;
                default -> Form.ONE_SHOT;
            };
            text = text.substring(type.end());
        }
        var category = text.equals("drums") || text.equals("drum") ? Kind.DRUMS : CATEGORY_TERMS.get(text);
        if (category == null && !text.startsWith("name:")) {
            for (var kind : Kind.values()) {
                if (kind.label.equalsIgnoreCase(text) || kind.name().replace('_', ' ').equalsIgnoreCase(text)) {
                    category = kind;
                    break;
                }
            }
        }
        boolean categoryOnly = category != null;
        if (text.startsWith("name:")) text = text.substring(5).strip();
        if (text.isEmpty() && form == null && source == null && filters.count() == 0) {
            return new Search(this, points.size());
        }

        var matches = new ArrayList<Point>();
        var order = Comparator.comparingDouble(Match::distance).thenComparing(match -> match.point.file);
        var nearest = new PriorityQueue<>(NEIGHBORS, order.reversed());
        int count = 0;
        for (Point point : points) {
            if (!filters.matches(point)) continue;
            if (form != null && point.form != form) continue;
            if (categoryOnly ? !categoryMatches(category, point.kind)
                    : !text.isEmpty() && !point.name.toLowerCase(Locale.ROOT).contains(text)) continue;
            if (source == null) {
                matches.add(point);
            } else {
                if (point.sound == null || point.file.equals(source.file)) continue;
                double distance = point.sound.similarityDistance(source.sound);
                if (!Double.isFinite(distance)) continue;
                if (form == null && filters.form() == null && point.form != null && source.form != null
                        && point.form != Form.UNKNOWN && source.form != Form.UNKNOWN
                        && point.form != source.form) {
                    distance += .12;
                }
                var match = new Match(point, distance);
                if (nearest.size() < NEIGHBORS || order.compare(match, nearest.element()) < 0) {
                    if (nearest.size() == NEIGHBORS) nearest.remove();
                    nearest.add(match);
                }
            }
            count++;
        }
        if (source != null) {
            matches.add(source);
            var ranked = nearest.stream().sorted(order).toList();
            for (int i = 0; i < ranked.size(); i++) {
                var point = ranked.get(i).point;
                if (!arrangeSimilar) {
                    matches.add(point);
                    continue;
                }
                double angle = i * GOLDEN_ANGLE;
                double radius = Math.sqrt((i + 1.0) / ranked.size());
                double x = spread(source.x, similarityRegion.x, similarityRegion.span, radius * Math.cos(angle));
                double y = spread(source.y, similarityRegion.y, similarityRegion.span, radius * Math.sin(angle));
                matches.add(point.place(point.kind, x, y));
            }
        }
        return new Search(new Galaxy(matches), count);
    }

    private static boolean categoryMatches(Kind category, Kind candidate) {
        return switch (category) {
            case DRUMS -> Filters.Category.DRUMS.matches(candidate);
            case CYMBAL -> Filters.Category.CYMBALS.matches(candidate);
            case PERCUSSION -> Filters.Category.PERCUSSION.matches(candidate);
            case FX -> Filters.Category.FX.matches(candidate);
            default -> category == candidate;
        };
    }

    private static double spread(double anchor, double start, double span, double direction) {
        double margin = span * .035;
        double low = Math.min(anchor, start + margin);
        double high = Math.max(anchor, start + span - margin);
        double limit = direction < 0 ? anchor - low : high - anchor;
        if (limit < span * .10 && high - low - limit > limit) {
            return anchor - direction * Math.min(high - low - limit, span * .49);
        }
        return anchor + direction * Math.min(limit, span * .49);
    }

    // Only the bundled examples use this overload. Real library rows supply their own
    // descriptors, including explicit unknowns. Read the small demo table once per package.
    private static Path demoDirectory;
    private static Map<Path, Point> demoPoints = Map.of();

    static synchronized Point indexed(Path file, double seconds) {
        Path directory = file.getParent();
        if (directory != null && directory.endsWith("demo") && !directory.equals(demoDirectory)) {
            demoPoints = readDemo(directory);
            demoDirectory = directory;
        }
        Point demo = demoPoints.get(file);
        return demo != null ? demo : indexed(file, seconds, null, null, null);
    }

    private static Map<Path, Point> readDemo(Path directory) {
        var entries = new ArrayList<Point>();
        try {
            for (String line : java.nio.file.Files.readAllLines(directory.resolve("analysis.tsv"))) {
                String[] row = line.split("\t", -1);
                if (row.length != 6) throw new IllegalArgumentException("Invalid demo descriptor");
                SampleFacts facts = SampleFacts.decode(row[5]);
                Double length = facts.get("length");
                if (length == null || row[4].isEmpty()) throw new IllegalArgumentException("Incomplete demo descriptor");
                entries.add(indexed(directory.resolve(row[0]), length,
                        Sound.decodeNative(row[4]), Form.decode(row[1]), Pitch.decode(row[2]),
                        Kind.valueOf(row[3])).withFacts(facts));
            }
        } catch (java.io.IOException | IllegalArgumentException failure) {
            // An older package may have only WAV files. Keep those playable.
            return Map.of();
        }
        return analyzed(entries).byFile;
    }

    static Point indexed(Path file, double seconds, Sound sound, Form form, Pitch pitch) {
        return indexed(file, seconds, sound, form, pitch, null);
    }

    static Point indexed(Path file, double seconds, Sound sound, Form form, Pitch pitch, Kind detected) {
        String name = file.getFileName().toString();
        Kind kind = detected == null ? Kind.OTHER : detected;
        long hash = 0xcbf29ce484222325L;
        for (char ch : file.toString().toCharArray()) hash = (hash ^ ch) * 0x100000001b3L;
        double angle = ((hash >>> 32) + .5) / 0x1.0p32 * Math.TAU;
        double radius = Math.sqrt((Integer.toUnsignedLong((int) hash) + .5) / 0x1.0p32);
        double duration = Math.clamp(Math.log10(Math.max(.01, seconds)) / 3, -.65, .65);
        double spread = kind == Kind.OTHER ? .21 : .12;
        long order = hash;
        order = (order ^ order >>> 30) * 0xbf58476d1ce4e5b9L;
        order = (order ^ order >>> 27) * 0x94d049bb133111ebL;
        order ^= order >>> 31;
        return new Point(file, name, kind, kind.x + spread * radius * Math.cos(angle) + duration * .075,
                kind.y + spread * .85 * radius * Math.sin(angle), sound,
                form, pitch, form != null, detected != null, order);
    }

    List<Point> visible(View view, int limit) {
        if (root == null) return List.of();
        var result = new ArrayList<Point>(Math.min(limit, points.size()));
        root.sample(view, limit, result);
        return result;
    }

    private static final class Node {
        final double left, top, right, bottom;
        final Point first;
        final int size;
        final List<Point> points;
        final List<Node> children;

        Node(List<Point> source, double x, double y, double span, int depth) {
            size = source.size();
            Point representative = source.getFirst();
            double minX = 1, minY = 1, maxX = 0, maxY = 0;
            for (Point point : source) {
                minX = Math.min(minX, point.x); minY = Math.min(minY, point.y);
                maxX = Math.max(maxX, point.x); maxY = Math.max(maxY, point.y);
                if (Long.compareUnsigned(point.order, representative.order) < 0) representative = point;
            }
            first = representative;
            left = minX; top = minY; right = maxX; bottom = maxY;
            if (source.size() <= 24 || depth == 24) {
                var leaf = new ArrayList<>(source);
                leaf.sort((a, b) -> Long.compareUnsigned(a.order, b.order));
                points = List.copyOf(leaf);
                children = List.of();
                return;
            }
            points = List.of();
            double half = span / 2;
            var quadrants = List.of(new ArrayList<Point>(), new ArrayList<Point>(),
                    new ArrayList<Point>(), new ArrayList<Point>());
            for (Point point : source) {
                int column = point.x >= x + half ? 1 : 0;
                int row = point.y >= y + half ? 1 : 0;
                quadrants.get(row * 2 + column).add(point);
            }
            var nodes = new ArrayList<Node>(4);
            for (int i = 0; i < 4; i++) {
                if (!quadrants.get(i).isEmpty()) {
                    nodes.add(new Node(quadrants.get(i), x + i % 2 * half, y + i / 2 * half, half, depth + 1));
                }
            }
            children = nodes;
        }

        private boolean outside(View view) {
            return right < view.x || bottom < view.y || left > view.x + view.span || top > view.y + view.span;
        }

        private boolean inside(View view) {
            return left >= view.x && top >= view.y && right <= view.x + view.span && bottom <= view.y + view.span;
        }

        private static boolean contains(View view, Point point) {
            return point.x >= view.x && point.x <= view.x + view.span
                    && point.y >= view.y && point.y <= view.y + view.span;
        }

        private int count(View view) {
            if (outside(view)) return 0;
            if (inside(view)) return size;
            int visible = 0;
            for (Point point : points) if (contains(view, point)) visible++;
            for (Node child : children) visible += child.count(view);
            return visible;
        }

        void sample(View view, int budget, List<Point> output) {
            if (budget <= 0 || outside(view)) return;
            if (budget == 1 && inside(view)) {
                output.add(first);
                return;
            }
            if (children.isEmpty()) {
                for (Point point : points) {
                    if (contains(view, point)) output.add(point);
                    else continue;
                    if (--budget == 0) break;
                }
                return;
            }
            // Dense neighborhoods get more representatives, while smaller groups stay discoverable.
            int n = children.size();
            int[] visible = new int[n], quotas = new int[n];
            double[] weights = new double[n];
            for (int i = 0; i < n; i++) {
                visible[i] = children.get(i).count(view);
                weights[i] = Math.pow(visible[i], .74);
            }
            for (int j = 0; j < budget; j++) {
                int best = -1;
                double weight = 0;
                for (int i = 0; i < n; i++) {
                    if (quotas[i] >= visible[i]) continue;
                    double next = weights[i] / (quotas[i] + 1);
                    if (next > weight) {
                        weight = next;
                        best = i;
                    }
                }
                if (best < 0) break;
                quotas[best]++;
            }
            for (int i = 0; i < n; i++) children.get(i).sample(view, quotas[i], output);
        }
    }
}
