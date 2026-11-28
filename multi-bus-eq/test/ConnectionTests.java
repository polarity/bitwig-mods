package com.bitwig.mods.multibuseq;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Identity and recall scenarios independent of a running DAW. */
public final class ConnectionTests {
    private static int checks;
    private static final UUID DRUMS = UUID.fromString("00000000-0000-4000-8000-000000000001");
    private static final UUID BASS = UUID.fromString("00000000-0000-4000-8000-000000000002");
    private static final UUID EQ_A = UUID.fromString("00000000-0000-4000-8000-000000000003");
    private static final UUID EQ_B = UUID.fromString("00000000-0000-4000-8000-000000000004");
    public static void main(String[] args) {
        var first = new Connections.Entry(DRUMS, EQ_A, "Same name", true);
        var second = new Connections.Entry(BASS, EQ_B, "Same name", true);
        var bank = Connections.empty().connect(first).connect(second);
        check(bank.entries().size() == 2, "identically named tracks remain distinct");
        check(Connections.decode(bank.encode()).entries().equals(bank.entries()), "saved device and track UUIDs survive recall");
        var ordered = bank.inProjectOrder(List.of(BASS, DRUMS));
        check(ordered.entries().getFirst().track().equals(BASS), "tabs follow reordered native tracks");
        check(ordered.entries().getFirst().device().equals(EQ_B), "reordering cannot bind an adjacent EQ");
        check(bank.entries().getFirst().track().equals(DRUMS), "display order does not rewrite saved state");
        check(bank.inProjectOrder(List.of(BASS)).entries().getLast().equals(first), "missing track retains its exact binding for reconnect/Undo");
        var hidden = bank.visibility(EQ_A);
        check(!hidden.entries().getFirst().visible() && hidden.entries().getLast().visible(), "visibility belongs to one bus");
        check(bank.entries().getFirst().visible(), "visibility edit leaves the previous Undo payload intact");
        var fftHidden = bank.spectrum(EQ_A);
        var slow = fftHidden.rates(Set.of(EQ_A, EQ_B), 0.18);
        check(slow.entries().stream().allMatch(e -> e.fallRate() == 0.18), "shared speed includes hidden spectra");
        check(!slow.entries().getFirst().spectrum(), "changing speed preserves visibility");
        check(Connections.decode(slow.encode()).entries().equals(slow.entries()), "fractional speeds survive project recall");
        check(Connections.decode(bank.encode()).entries().stream().allMatch(e -> e.fallRate() == null), "older projects follow native speed");
        var cleared = slow.rates(Set.of(EQ_A), null);
        check(cleared.entries().getFirst().fallRate() == null && cleared.entries().getLast().fallRate() == 0.18, "preset clears only targeted overrides");
        check(slow.remove(EQ_A).connect(first).entries().getLast().fallRate() == null, "reconnecting releases the old speed override");
        refuses(() -> Connections.decode(slow.encode().replace("0.18", "-1")), "negative stored speed is refused");
        refuses(() -> Connections.decode(slow.encode().replace("0.18", "25")), "excessive stored speed is refused");
        check(!fftHidden.entries().getFirst().spectrum() && fftHidden.entries().getLast().spectrum(), "spectra can be selected independently per bus");
        check(fftHidden.entries().getFirst().visible(), "hiding a spectrum retains its EQ curve");
        check(hidden.entries().getFirst().spectrum(), "hiding an EQ curve retains its spectrum");
        check(Connections.decode(fftHidden.encode()).entries().equals(fftHidden.entries()), "spectrum choices survive project recall");
        check(Connections.decode(bank.encode().replace(",\"spectrum\":true", "")).entries().stream().allMatch(Connections.Entry::spectrum), "legacy connections enable background spectra by default");
        refuses(() -> Connections.decode(bank.encode().replace("\"spectrum\":true", "\"spectrum\":\"yes\"")), "invalid spectrum selection is refused");
        var removed = bank.remove(EQ_A);
        check(removed.entries().equals(List.of(second)), "disconnect leaves other buses unchanged");
        check(bank.entries().size() == 2, "disconnect does not mutate the previous payload");
        var replacement = new Connections.Entry(DRUMS, UUID.randomUUID(), "Renamed Drums", false);
        check(bank.connect(replacement).entries().stream().filter(e -> e.track().equals(DRUMS)).count() == 2, "different EQs on the same track keep independent tabs");
        check(bank.connect(replacement).entries().contains(second), "reconnect cannot replace another bus's equalizer");
        check(bank.inProjectOrder(List.of(UUID.randomUUID())).entries().equals(bank.entries()), "copies with fresh UUIDs never steal original connections");
        refuses(() -> new Connections(List.of(first, first)), "duplicate device bindings are rejected");
        refuses(() -> new Connections(List.of(first, new Connections.Entry(BASS, EQ_A, "Bass", true))), "one device cannot be ambiguously bound twice");
        refuses(() -> Connections.decode(bank.encode().replace("\"format\":2", "\"format\":3")), "future format is refused");
        refuses(() -> Connections.decode(bank.encode().replace("\"visible\":true", "\"visible\":\"yes\"")), "corrupt visibility is refused");
        refuses(() -> Connections.decode(bank.encode().replace(EQ_A.toString(), "1-1-1-1-1")), "noncanonical UUIDs are refused");
        refuses(() -> Connections.decode("{broken"), "truncated project data is refused");
        refuses(() -> Connections.decode("x".repeat(Connections.MAX_CHARACTERS + 1)), "oversized data is bounded");
        check(Connections.decode("").entries().isEmpty(), "projects without the mod's field start empty");
        String unicode = "Drums | \"A\"\nBäß 🎛";
        var renamed = new Connections(List.of(new Connections.Entry(DRUMS, EQ_A, unicode, true)));
        check(Connections.decode(renamed.encode()).entries().getFirst().name().equals(unicode), "arbitrary track labels roundtrip without changing identities");
        check(bank.connect(first).entries().size() == 2, "selecting an existing device never duplicates its binding");
        var linked = bank.link(EQ_A, EQ_B);
        check(linked.partner(EQ_A).equals(EQ_B) && linked.partner(EQ_B).equals(EQ_A), "inverse pairs are bidirectional");
        check(Connections.decode(linked.encode()).links().equals(linked.links()), "inverse pair identities survive save/reopen");
        check(linked.visibility(EQ_A).spectrum(EQ_B).links().equals(linked.links()), "graph selection retains inverse links");
        check(linked.inProjectOrder(List.of(BASS, DRUMS)).links().equals(linked.links()), "track reorder retains inverse links");
        check(linked.remove(EQ_A).links().isEmpty(), "removing a tab removes its inverse pair");
        check(linked.unlink(EQ_B).entries().equals(bank.entries()), "unlink preserves both EQ connections");
        check(bank.links().isEmpty(), "link edits preserve the previous Undo payload");
        refuses(() -> bank.link(EQ_A, EQ_A), "self links are refused");
        refuses(() -> bank.link(EQ_A, UUID.randomUUID()), "missing partner is refused");
        refuses(() -> new Connections(bank.entries(), List.of(new Connections.Link(EQ_A, EQ_B), new Connections.Link(EQ_B, EQ_A))), "duplicate/cyclic pairs are refused");
        var third = bank.connect(replacement).link(EQ_A, EQ_B).link(EQ_A, replacement.device());
        check(third.links().size() == 1 && third.partner(EQ_B) == null, "relink replaces old partner without a link chain");
        check(Connections.decode(bank.encode().replace("\"format\":2", "\"format\":1")).entries().equals(bank.entries()), "dev.1–5 projects migrate by exact device identity");
        System.out.println("MULTI_BUS_EQ_CONNECTIONS_OK checks=" + checks);
    }
    private static void check(boolean condition, String label) { checks++; if (!condition) throw new AssertionError(label); }
    private static void refuses(Runnable action, String label) {
        try { action.run(); } catch (IllegalArgumentException expected) { check(true, label); return; }
        throw new AssertionError(label);
    }
}
