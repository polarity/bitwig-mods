package com.bitwig.mods.agentbridge;

import com.bitwig.base.async.PPR; // native completion callback
import com.bitwig.flt.app.Hvv; // running Studio application
import com.bitwig.flt.app.gEH; // resolves packaged content files by UUID
import com.bitwig.flt.document.core.master.CmH;
import com.bitwig.flt.document.core.master.device.EXx; // fixed-layout module grid of Polymer, Filter+ and Sweep
import com.bitwig.flt.document.core.master.device.ZFS; // Grid module
import com.bitwig.flt.document.core.master.device.utt; // native device
import com.bitwig.flt.packaging.core.SJF; // native content registry
import com.bitwig.flt.packaging.core.odK; // native catalog entry

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import static com.bitwig.mods.agentbridge.ProjectAccess.fields;

/**
 * Reads and switches the modules in the swappable slots of Polymer, Filter+ and Sweep.
 *
 * <p>These devices keep a fixed-layout module grid. Their panels address each slot by the
 * module's position in the grid's module list. The slot menu (Bitwig's ModuleSlot widget) calls
 * {@code ModuleGrid.replace(slotModule, modulePath, callback)}, which loads the module file and
 * converts the slot module in place, keeping its list position, canvas position and compatible
 * cables. This class calls that same method with the same module files. The choices mirror the
 * menu's own tables for oscillators, filters, envelopes and shapers.
 */
final class DeviceSlots {
    private record Choice(String category, UUID uuid) {}

    private record Slot(String key, String label, int index, List<Choice> choices) {
        boolean allows(UUID uuid) {
            return choices.stream().anyMatch(choice -> choice.uuid().equals(uuid));
        }
    }

    private record Layout(String device, UUID uuid, List<Slot> slots) {
        int fixedModules() {
            return slots.stream().mapToInt(Slot::index).max().orElse(-1) + 1;
        }
    }

    private static List<Layout> layouts;

    private DeviceSlots() {}

    /** Slot tables in the order and grouping of Bitwig's slot menus, and each device's slot positions. */
    private static synchronized List<Layout> layouts() {
        if (layouts == null) {
            var oscillators = List.of(
                    new Choice("Geometric", SJF.ZeX), new Choice("Geometric", SJF.cIi),
                    new Choice("Geometric", SJF.ARc), new Choice("Geometric", SJF.kT),
                    new Choice("Techniques", SJF.rtH), new Choice("Techniques", SJF.ttX),
                    new Choice("Techniques", SJF.OqG), new Choice("Techniques", SJF.pDG),
                    new Choice("Data", SJF.U3g), new Choice("Data", SJF.ZNA));
            var filters = List.of(
                    new Choice("Structural", SJF.eRI), new Choice("Structural", SJF.GDV),
                    new Choice("Structural", SJF.Uaa), new Choice("Structural", SJF.ZKI),
                    new Choice("Inspired", SJF.HzK), new Choice("Inspired", SJF.HWo),
                    new Choice("Inspired", SJF.dFd),
                    new Choice("Character", SJF.LdK), new Choice("Character", SJF.wxu),
                    new Choice("Character", SJF.CBO));
            var envelopes = List.of(
                    new Choice("Parametric", SJF.GN), new Choice("Parametric", SJF.BGy),
                    new Choice("Parametric", SJF.oMJ), new Choice("Free", SJF.iJK),
                    new Choice("Physical", SJF.pWO));
            var shapers = List.of(
                    new Choice("One Knob", SJF.bqN), new Choice("One Knob", SJF.iMt),
                    new Choice("One Knob", SJF.qWE), new Choice("One Knob", SJF.qwI),
                    new Choice("One Knob", SJF.mbv),
                    new Choice("Parametric", SJF.fxI), new Choice("Parametric", SJF.Bc),
                    new Choice("Parametric", SJF.C2c), new Choice("Parametric", SJF.YU),
                    new Choice("Character", SJF.FLn), new Choice("Character", SJF.Vbv),
                    new Choice("Character", SJF.xx), new Choice("Character", SJF.vgk),
                    new Choice("Character", SJF.Lna));
            layouts = List.of(
                    new Layout("Polymer", SJF.FOm, List.of(
                            new Slot("oscillator", "Oscillator", 14, oscillators),
                            new Slot("filter", "Filter", 4, filters),
                            new Slot("amp_envelope", "Amp Envelope", 1, envelopes),
                            new Slot("filter_envelope", "Filter Envelope", 3, envelopes))),
                    new Layout("Filter+", SJF.jTT, List.of(
                            new Slot("filter", "Filter", 1, filters),
                            new Slot("shaper", "Shaper", 3, shapers))),
                    new Layout("Sweep", SJF.YfP, List.of(
                            new Slot("filter_a", "Filter A", 1, filters),
                            new Slot("filter_b", "Filter B", 13, filters),
                            new Slot("shaper", "Shaper", 3, shapers))));
        }
        return layouts;
    }

    private static Layout layout(utt device) {
        if (!(device.Qnz() instanceof EXx)) return null;
        UUID type = device.beI();
        return layouts().stream().filter(layout -> layout.uuid().equals(type)).findFirst().orElse(null);
    }

    /** Whether the device is Polymer, Filter+ or Sweep, whose panel addresses built-in Grid modules. */
    static boolean hasLayout(utt device) {
        return layout(device) != null;
    }

    /** Modules that sit in one of the device's panel slots, such as Polymer's filter. Empty for other devices. */
    static Set<ZFS> slotModules(utt device) {
        Set<ZFS> result = Collections.newSetFromMap(new IdentityHashMap<>());
        Layout layout = layout(device);
        if (layout == null) return result;
        EXx grid = (EXx) device.Qnz();
        for (Slot slot : layout.slots()) {
            ZFS module = grid.Anf(slot.index());
            if (module != null) result.add(module);
        }
        return result;
    }

    /** Whether grid_edit would shift a module that the device's panel addresses by position. */
    static boolean isFixedModule(utt device, ZFS module) {
        Layout layout = layout(device);
        if (layout == null) return false;
        int index = device.Qnz().dvk().indexOf(module);
        int fixed = layout.fixedModules();
        var template = ((EXx) device.Qnz()).JrT(); // the device's built-in module description
        if (template != null) fixed = Math.max(fixed, template.scr().size());
        return index >= 0 && index < fixed;
    }

    static RequestError fixedModuleError(utt device) {
        String name = layout(device).device();
        return new RequestError("fixed_slot_module",
                name + " addresses its built-in modules by position, so grid_edit cannot remove them. "
                        + "Use device_slot_set to switch its slot modules. "
                        + "Build patches that need other modules in Poly Grid or FX Grid.");
    }

    static Map<String, Object> read(utt device, Function<Object, String> id) {
        Layout layout = checked(device);
        EXx grid = (EXx) device.Qnz();
        var items = new ArrayList<Map<String, Object>>();
        for (Slot slot : layout.slots()) {
            ZFS module = grid.Anf(slot.index());
            UUID current = UUID.fromString(module.p1J().beI());
            var choices = new ArrayList<Map<String, Object>>();
            for (Choice choice : slot.choices()) {
                choices.add(fields("category", choice.category(), "name", name(choice.uuid()),
                        "module_uuid", choice.uuid().toString(), "current", choice.uuid().equals(current)));
            }
            var item = fields("slot", slot.key(), "label", slot.label(), "module_id", id.apply(module),
                    "module_uuid", current.toString(), "name", module.af(), "choices", choices);
            if (!slot.allows(current)) {
                item.put("layout_error", "The module at this slot's position is not a " + kind(slot)
                        + " module. The " + layout.device() + " module list was changed outside its slots.");
            }
            items.add(item);
        }
        return fields("device_id", id.apply(device), "device", layout.device(), "slots", items);
    }

    /** Switches one slot through the device's native replace operation and completes after Bitwig confirms. */
    static CompletableFuture<Object> set(CmH document, utt device, String slotKey, UUID uuid,
                                         Supplier<Object> readBack) {
        Layout layout = checked(device);
        EXx grid = (EXx) device.Qnz();
        if (device.zFd()) throw Arguments.invalid("This " + layout.device() + " device is read-only.");
        Slot slot = layout.slots().stream().filter(item -> item.key().equals(slotKey)).findFirst()
                .orElseThrow(() -> Arguments.invalid(layout.device() + " slots are "
                        + layout.slots().stream().map(Slot::key).collect(Collectors.joining(", ")) + "."));
        if (!slot.allows(uuid)) {
            throw Arguments.invalid("That module is not available in the " + layout.device() + " " + slot.label()
                    + " slot. Read the choices with device_slots_get.");
        }
        ZFS current = grid.Anf(slot.index());
        UUID currentUuid = UUID.fromString(current.p1J().beI());
        if (!slot.allows(currentUuid)) {
            throw new RequestError("slot_layout",
                    "The " + layout.device() + " " + slot.label() + " slot holds " + current.af() + ", not a " + kind(slot)
                            + " module. Its module list was changed outside the slots. Undo that change or load a fresh "
                            + layout.device() + ".");
        }
        var history = document.Wtv().Hqm();
        if (history != null && history.Gef()) {
            throw new RequestError("bitwig_busy", "Finish the current Bitwig edit before switching a slot module.");
        }
        var result = new CompletableFuture<Object>();
        if (currentUuid.equals(uuid)) { // the menu also ignores the selected entry
            result.complete(readBack.get());
            return result;
        }
        if (!(Hvv.mEL() instanceof gEH studio)) throw new RequestError("bitwig_busy", "Bitwig is still starting.");
        File file;
        try {
            file = studio.Gef(uuid); // the packaged .bwmodule file the menu loads
        } catch (Exception failure) {
            throw new RequestError("grid_module_unavailable", "Bitwig could not find that module file.");
        }
        grid.beI(current, file.getAbsolutePath(), new PPR() {
            @Override public void beI(Object replacement) {
                try {
                    document.waj().asyncExec(() -> {
                        try {
                            result.complete(readBack.get());
                        } catch (Throwable failure) {
                            result.completeExceptionally(failure);
                        }
                    });
                } catch (Throwable failure) {
                    result.completeExceptionally(failure);
                }
            }

            @Override public void beI(Exception failure) {
                AgentBridge.MOD.log("could not replace slot module", failure);
                result.completeExceptionally(new RequestError("slot_switch_failed", "Bitwig could not switch the slot module."));
            }
        });
        return result;
    }

    private static Layout checked(utt device) {
        Layout layout = layout(device);
        if (layout == null) throw new RequestError("no_device_slots", "Choose a Polymer, Filter+ or Sweep device.");
        if (device.Qnz().dvk().size() < layout.fixedModules()) {
            throw new RequestError("slot_layout", "This " + layout.device() + " has fewer modules than its slot layout needs.");
        }
        return layout;
    }

    private static String kind(Slot slot) {
        return slot.label().replaceAll(" [AB]$", "").toLowerCase(Locale.ROOT);
    }

    private static String name(UUID uuid) {
        odK definition = SJF.Gef(uuid);
        return definition == null ? uuid.toString() : definition.Gef();
    }
}
