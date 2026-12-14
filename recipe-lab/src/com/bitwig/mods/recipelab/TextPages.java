package com.bitwig.mods.recipelab;

/** Pixel offsets for a bounded text viewport; independent of native widgets. */
record TextPages(double offset, double maximum, double viewport, int firstLine, double remainder) {
    static TextPages at(double requested, int lines, double lineHeight, double available) {
        if(lines<0 || !Double.isFinite(requested) || !Double.isFinite(lineHeight) || lineHeight<=0
                || !Double.isFinite(available))throw new IllegalArgumentException("Invalid text viewport.");
        double viewport=Math.max(lineHeight,available);
        double maximum=Math.max(0,lines*lineHeight-viewport);
        double offset=Math.max(0,Math.min(maximum,requested));
        int first=(int)(offset/lineHeight);
        return new TextPages(offset,maximum,viewport,first,offset-first*lineHeight);
    }
    double next(){return Math.min(maximum,offset+viewport);}
    double previous(){return Math.max(0,offset-viewport);}
}
