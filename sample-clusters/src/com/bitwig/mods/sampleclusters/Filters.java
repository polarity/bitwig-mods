package com.bitwig.mods.sampleclusters;

record Filters(Galaxy.Form form, Category category, Integer root, Pitch.Mode mode, double minLength, double maxLength) {
    Filters(Galaxy.Form form, Category category, Integer root, Pitch.Mode mode) {
        this(form, category, root, mode, 0, Double.POSITIVE_INFINITY);
    }
    static final Filters ALL = new Filters(null, null, null, null);

    enum Category {
        DRUMS("Drums", null), KICKS("Kicks", Galaxy.Kind.KICK), SNARES("Snares", Galaxy.Kind.SNARE),
        CLAPS("Claps", Galaxy.Kind.CLAP), HATS("Hats", Galaxy.Kind.HAT), CYMBALS("Cymbals", Galaxy.Kind.CYMBAL),
        PERCUSSION("Percussion", Galaxy.Kind.PERCUSSION), BASS("Bass", Galaxy.Kind.BASS),
        LEADS("Leads", Galaxy.Kind.LEAD), PADS("Pads", Galaxy.Kind.PAD), FX("FX", Galaxy.Kind.FX),
        BONGOS("Bongos / Congas", Galaxy.Kind.BONGO), CRASHES("Crashes", Galaxy.Kind.CRASH),
        RIDES("Rides", Galaxy.Kind.RIDE), METAL("Metal Hits", Galaxy.Kind.METAL),
        SNAPS("Snips / Snaps", Galaxy.Kind.SNAP), TOMS("Toms", Galaxy.Kind.TOM),
        GUIRO("Vibraslap / Guiro", Galaxy.Kind.GUIRO), SCRATCHES("Vinyl Scratches", Galaxy.Kind.SCRATCH),
        WOOD("Wood Hits", Galaxy.Kind.WOOD), ZAPS("Zaps / Blips", Galaxy.Kind.ZAP),
        HIGH_KEYS("Blips / HighKeys", Galaxy.Kind.HIGH_KEY), STABS("Stabs / Orch. Hits", Galaxy.Kind.STAB),
        BELLS("Triangles / Bells", Galaxy.Kind.BELL), VOICE("Voice / Acapella", Galaxy.Kind.VOICE),
        BREAKS("Breaks / Smashes", Galaxy.Kind.BREAK), CRACKS("Cracks / Rustle", Galaxy.Kind.CRACK),
        EXPLOSIONS("Explosions / Shots", Galaxy.Kind.EXPLOSION), NATURE("Nature / Atmosphere", Galaxy.Kind.NATURE),
        NOISE("Noise / Distortion", Galaxy.Kind.NOISE), SWEEPS("Sweeps / Lasers", Galaxy.Kind.SWEEP),
        WHOOSHES("Whooshes / Whips", Galaxy.Kind.WHOOSH),
        TONAL("Tonal & melodic", null), TEXTURES("Texture & effects", null);

        final String label;
        final Galaxy.Kind kind;

        Category(String label, Galaxy.Kind kind) {
            this.label = label;
            this.kind = kind;
        }

        boolean matches(Galaxy.Kind value) {
            if (value == null) return false;
            if (this == TONAL) return switch(value) {
                case LEAD, HIGH_KEY, STAB, BELL, VOICE -> true;
                default -> false;
            };
            if (this == TEXTURES) return value == Galaxy.Kind.PAD || FX.matches(value);
            if (this == CYMBALS && (value == Galaxy.Kind.CRASH || value == Galaxy.Kind.RIDE)) return true;
            if (this == PERCUSSION && switch(value) {
                case BONGO, METAL, SNAP, TOM, GUIRO, SCRATCH, WOOD, ZAP -> true;
                default -> false;
            }) return true;
            if (this == FX && switch(value) {
                case BREAK, CRACK, EXPLOSION, NATURE, NOISE, SWEEP, WHOOSH -> true;
                default -> false;
            }) return true;
            if (this != DRUMS) return kind == value;
            return switch (value) {
                case DRUMS, KICK, SNARE, CLAP, HAT, CYMBAL, PERCUSSION,
                        BONGO, CRASH, RIDE, METAL, SNAP, TOM, GUIRO, SCRATCH, WOOD, ZAP -> true;
                default -> false;
            };
        }
    }

    int count() {
        return (form == null ? 0 : 1) + (category == null ? 0 : 1)
                + (root == null ? 0 : 1) + (mode == null ? 0 : 1)
                + (minLength > 0 || Double.isFinite(maxLength) ? 1 : 0);
    }

    boolean matches(Galaxy.Point point) {
        if (minLength > 0 || Double.isFinite(maxLength)) {
            double length = SampleColumns.duration(point);
            if (!Double.isFinite(length) || length < minLength || length > maxLength) return false;
        }
        if (form != null && point.form() != form) return false;
        if (category != null && !category.matches(point.kind())) return false;
        Pitch pitch = point.pitch();
        return (root == null || pitch != null && pitch.root() == root)
                && (mode == null || pitch != null && pitch.mode() == mode);
    }
}
