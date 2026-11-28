package com.bitwig.mods.multibuseq;

import bitwig.obf.Sxr;
import bitwig.obf.dAa;
import bitwig.obf.iok;
import com.bitwig.graphics.SYo;

/** Keep Bitwig's button gestures and enabled state, and paint a compact, flat face. */
final class FlatButton extends dAa {
    private static final iok FACE = iok.cfM(65, 68, 71), ROW = iok.cfM(47, 50, 52);
    private static final iok SELECTED = iok.cfM(58, 75, 78), DISABLED = iok.cfM(48, 50, 52);
    private static final iok INK = iok.cfM(230, 232, 232), MUTED = iok.cfM(141, 147, 149);
    private String caption, detail;
    private iok stripe;
    private boolean selected, dropdown;

    FlatButton(String caption, Runnable action) {
        this.caption = caption;
        Hnt(x3t(), TMF);
        H_();
        a_(GraphSize.FILL);
        MRY(new Sxr(25));
        E3(0.5f);
        Hnt(action);
    }
    void caption(String next) {
        if (!caption.equals(next)) { caption = next; jbi(); }
    }
    void dropdown() { dropdown = true; }
    void row(iok color, String secondLine) {
        stripe = color; detail = secondLine;
        MRY(new Sxr(detail == null ? 30 : 41));
    }
    void stripe(iok color) {
        if (!color.equals(stripe)) { stripe = color; jbi(); }
    }
    void selected(boolean value) {
        if (value != selected) { selected = value; jbi(); }
    }
    @Override public void cfM(SYo g) {
        boolean enabled = nOs().getBoolValue();
        var face = enabled ? selected ? SELECTED : stripe == null ? FACE : ROW : DISABLED;
        g.Hnt(face); g.Hnt(0, 0, Sxo(), yiX(), eLY(3)); g.wGc();
        if (stripe != null || selected) {
            g.Hnt(stripe == null ? iok.cfM(231, 150, 78) : stripe);
            g.MRY(0, eLY(3), eLY(3), yiX() - eLY(6)); g.wGc();
        }
        var font = kI_().cfM(MrC(), this);
        g.cfM(font);
        long x = eLY(9), room = Sxo() - x - eLY(5);
        if (dropdown) {
            double right = Sxo() - eLY(8), mid = yiX() / 2.0;
            g.Hnt(enabled ? INK : MUTED);
            g.nVd(); g.MRY(right - eLY(7), mid - eLY(1)); g.cfM(right, mid - eLY(1));
            g.cfM(right - eLY(3), mid + eLY(3)); g.wGc();
            room -= eLY(15);
        }
        double baseline = (yiX() + font.cfM().cfM() - font.cfM().MRY()) / 2;
        g.cfM(x, baseline - (detail == null ? 0 : eLY(7)), fit(font, caption, room), enabled ? INK : MUTED);
        if (detail != null) g.cfM(x, baseline + eLY(8), fit(font, detail, room), MUTED);
    }
    static String fit(com.bitwig.graphics.Hpk font, String label, long width) {
        if (font.cfM(label).IwV() <= width) return label;
        int low = 0, high = label.codePointCount(0, label.length());
        while (low < high) {
            int mid = (low + high + 1) / 2;
            String prefix = label.substring(0, label.offsetByCodePoints(0, mid));
            if (font.cfM(prefix + "…").IwV() <= width) low = mid; else high = mid - 1;
        }
        return low == 0 ? "" : label.substring(0, label.offsetByCodePoints(0, low)) + "…";
    }
}
