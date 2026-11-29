package com.bitwig.mods.shapeamounts;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import bitwig.obf.NSu;
import bitwig.obf.Wrh;
import bitwig.obf.arz;
import bitwig.obf.dLg;
import bitwig.obf.dLk;
import bitwig.obf.dXL;
import bitwig.obf.doV;
import bitwig.obf.dtt;
import bitwig.obf.dwF;
import bitwig.obf.eqA;
import bitwig.obf.eqv;
import bitwig.obf.eqw;
import com.bitwig.flt.document.core.master.dEy;
import bitwig.obf.ssE;
import com.bitwig.flt.document.core.iface.ijY;
import com.bitwig.flt.document.core.master.device.MappingFixture;
import com.bitwig.ramona.core.AAN;
import com.bitwig.ramona.core.ShapeUndoFixture;
import com.bitwig.ramona.core.qAF;
import com.bitwig.ramona.core.ytz;

public final class ShapeAmountsTests {
    public static void main(String[] args) {
        try {
            run(Path.of(args[0]));
        } catch (Exception | LinkageError | AssertionError failure) {
            failure.printStackTrace();
            System.exit(1);
        }
        System.exit(0); // The native document fixture starts a Bitwig event thread in this test JVM.
    }

    private static void run(Path scratch) throws Exception {
        sampling();
        graphicEditing();
        inspectorMapping();
        oneTarget();
        editorLayout();
        dragAcrossEvents(scratch);
        System.out.println("SHAPE_AMOUNTS_TEST_OK native layout, drag event boundaries, double-click edits, sampling, signed native amounts, Inspector order, stale targets, rollback, single target");
    }

    private static void sampling() {
        var linear = AmountCurve.fromAmounts(new double[]{1, 0});
        var quadratic = linear.bend(0, 0.25);
        for (int i = 0; i < 10; i++) {
            double x = AmountCurve.position(i, 10);
            near(i / 9.0, x);
            near(1 - i / 9.0, linear.at(x));
            near(Math.pow(1 - i / 9.0, 2), quadratic.at(x));
        }
        near(1, quadratic.at(0));
        near(0, quadratic.at(1));
        near(0.7901234567901234, quadratic.at(AmountCurve.position(1, 10)));
        near(0.6049382716049383, quadratic.at(AmountCurve.position(2, 10)));
        var values = new double[]{-0.83, 0.27, -0.19, 0};
        var reconstructed = AmountCurve.fromAmounts(values);
        for (int i = 0; i < values.length; i++) near(values[i], reconstructed.at(AmountCurve.position(i, values.length)));
        near(0.75, linear.bend(0, 0.75).at(0.5));
    }

    private static void graphicEditing() {
        double spacing = 0.01;
        var base = AmountCurve.fromAmounts(new double[]{1, 0});
        var curve = base.bend(0, 0.25);
        var split = curve.insert(0.35, curve.at(0.35), spacing);
        for (int i = 0; i < 10; i++) {
            double x = AmountCurve.position(i, 10);
            near(curve.at(x), split.at(x));
        }
        if (split.insert(0.355, 0, spacing) != split) throw new AssertionError("Overlapping control point");
        var moved = split.move(1, 0.72, -0.5, spacing);
        near(0.72, moved.points().get(1).x());
        near(-0.5, moved.at(0.72));
        near(1, moved.at(0));
        near(0, moved.at(1));
        near(0.99, moved.move(1, 2, 0, spacing).points().get(1).x());
        near(0.01, moved.move(1, -1, 0, spacing).points().get(1).x());
        near(0, moved.move(0, 0.8, -0.7, spacing).points().getFirst().x());
        near(1, moved.move(2, 0.2, 0.4, spacing).points().getLast().x());
        if (moved.remove(0) != moved || moved.remove(2) != moved) throw new AssertionError("Endpoint removed");
        if (!moved.remove(1).equals(base) || !moved.straighten().equals(base)) {
            throw new AssertionError("Removing the interior point did not restore the chord");
        }

        var flat = AmountCurve.fromAmounts(new double[10]);
        if (flat.points().size() != 2) throw new AssertionError("Flat run should have only its endpoints");
        var bowed = flat.bend(0, -0.75);
        near(-0.75, bowed.at(0.5));
        near(-0.75 * 4 * 4 / 9.0 * 5 / 9.0, bowed.at(AmountCurve.position(4, 10)));
        near(0, bowed.at(1));
        var bounded = base.bend(0, 1);
        near(1, bounded.at(0.25));
    }

    private static void inspectorMapping() {
        List<MappingFixture> nativeOrder = new ArrayList<>();
        ssE source = source(nativeOrder);
        var first = mapping(source, 2, -0.3);
        var second = mapping(source, 0.5, 0.2);
        var third = mapping(source, 17, -6);
        var fourth = mapping(source, 4, 0.1);
        // Use an order that differs from creation order, and leave a foreign target outside the native array.
        nativeOrder.addAll(List.of(third, first, fourth, second));
        var outside = mapping(source, 10, 8);
        var targets = MappingAmounts.capture(source);
        var initial = AmountCurve.fromAmounts(targets.read());
        if (!targets.apply(initial, () -> { throw new AssertionError("No-op opened Undo"); })) throw new AssertionError();
        near(-6, third.Bqk().getDoubleValue());
        near(-0.3, first.Bqk().getDoubleValue());
        var edit = AmountCurve.fromAmounts(new double[]{1, -1});
        if (targets.apply(edit, () -> false)) throw new AssertionError("Edited without Undo");
        near(-6, third.Bqk().getDoubleValue());
        if (!targets.apply(edit, () -> true)) throw new AssertionError("Edit was rejected");
        near(17, third.byf());
        near(2 / 3.0, first.byf());
        near(-4 / 3.0, fourth.byf());
        near(-0.5, second.byf());
        near(8, outside.byf());
        if (!targets.matches(edit)) throw new AssertionError("Curve and stored amounts differ");

        // A failure partway through a batch restores the amounts already written in that batch.
        qAF property = fourth.Bqk();
        fourth.propertyOverride = new qAF(property.J_(), property.Anf()) {
            @Override public void setDoubleValue(double value) { throw new IllegalStateException("test setter failure"); }
        };
        var failing = MappingAmounts.capture(source);
        expectFailure(() -> failing.apply(AmountCurve.fromAmounts(new double[]{-1, 1}), () -> true), "test setter failure");
        if (!failing.matches(edit)) throw new AssertionError("Write failure left a partial batch");

        Collections.swap(nativeOrder, 0, 1);
        if (targets.stillCurrent()) throw new AssertionError("Mapping swap went undetected");
        expectFailure(() -> targets.apply(initial, () -> true), "The modulation targets changed.");
        near(17, third.byf());
        Collections.swap(nativeOrder, 0, 1);
        third.destination = destination(17);
        if (targets.stillCurrent()) throw new AssertionError("Retargeted route went undetected");
    }

    private static void oneTarget() {
        near(0, AmountCurve.position(0, 1));
        List<MappingFixture> nativeOrder = new ArrayList<>();
        var source = source(nativeOrder);
        var mapping = mapping(source, 40, 10);
        nativeOrder.add(mapping);
        var targets = MappingAmounts.capture(source);
        var single = AmountCurve.fromAmounts(new double[]{-0.25});
        if (!targets.apply(single, () -> true)) throw new AssertionError("Single target edit was rejected");
        near(-10, mapping.byf());
        targets.apply(single.move(0, 0.9, 0, 0.01), () -> true);
        near(0, mapping.byf());
        if (nativeOrder.getFirst() != mapping) throw new AssertionError("Zero removed a mapping");
    }

    private static void editorLayout() {
        List<MappingFixture> routes = new ArrayList<>();
        var source = source(routes);
        // The graph is the same for every source. The single-target editor needs no themed button.
        routes.add(mapping(source, 1, -0.25));

        var editor = (doV) new ShapeEditor(null, MappingAmounts.capture(source)).build();
        var column = (dXL) editor.jF_();
        var graph = column.n_(0);
        long naturalHeight = graph.HMr();
        long maxWidth = graph.u2H();
        long minHeight = column.ohU();
        if (naturalHeight < graph.wGt(140) || maxWidth < graph.wGt(240) || minHeight < graph.wGt(140)) {
            throw new AssertionError("Inspector graph is not laid out: natural height=" + naturalHeight
                    + ", max width=" + maxWidth + ", column minimum height=" + minHeight);
        }
    }

    private static void dragAcrossEvents(Path scratch) throws Exception {
        List<MappingFixture> routes = new ArrayList<>();
        var source = source(routes);
        var target = mapping(source, 1, 0);
        routes.add(target);
        var document = new ShapeUndoFixture();
        var history = document.history(scratch, proxy(arz.class, Map.of()));
        try {
            var context = document.undoContext(history);
            var endEvent = context.getClass().getDeclaredMethod("BBg"); // native check from the crash stack
            endEvent.setAccessible(true);
            var instantaneous = new dEy();
            if (!instantaneous.beI(document, "Shape Amounts")) throw new AssertionError("Could not reproduce the old Undo mode");
            try {
                try {
                    endEvent.invoke(context);
                    throw new AssertionError("The native check accepted an unfinished instantaneous edit");
                } catch (InvocationTargetException failure) {
                    if (!(failure.getCause() instanceof IllegalStateException cause)
                            || !cause.getMessage().contains("instantaneous change")) throw failure;
                }
            } finally {
                instantaneous.Gef();
            }

            var editor = (doV) new ShapeEditor(document, MappingAmounts.capture(source)).build();
            var graph = ((dXL) editor.jF_()).n_(0);
            graph.beI(0, 0, 230, 158);
            double x = 39, center = 73;
            // Obtain the same gesture as an actual press. Synthetic moves use the native event type.
            var gesture = pointerPress(graph, x, center, 0);
            if (gesture == null) throw new AssertionError("Could not grab the curve point");
            var activeStep = context.getClass().getDeclaredMethod("sCA");
            activeStep.setAccessible(true);
            Object step = null;
            for (int change = 1; change <= 2; change++) {
                gesture.beI(new dLk(graph, null, 0, eqv.Gef(0), true, eqA.Gef(eqw.beI),
                        x, center - 31 * change, 0, 0, 0, 0, 0, 0, false, false, 0));
                near(change * 0.5, target.byf());
                Object currentStep = activeStep.invoke(context);
                if (!context.Gef() || currentStep == null || (step != null && currentStep != step)) {
                    throw new AssertionError("Drag must retain one native Undo group");
                }
                step = currentStep;
                endEvent.invoke(context);
            }
            var cancel = gesture.getClass().getMethod("jW_");
            cancel.setAccessible(true);
            cancel.invoke(gesture);
            if (context.Gef()) throw new AssertionError("Drag left a native Undo group open");
            endEvent.invoke(context);

            doubleClickEdits(document);
            if (context.Gef()) throw new AssertionError("Double-click left a native Undo group open");
            endEvent.invoke(context);
        } finally {
            history.byf();
        }
    }

    private static void doubleClickEdits(ShapeUndoFixture document) throws Exception {
        List<MappingFixture> routes = new ArrayList<>();
        var source = source(routes);
        for (int i = 0; i < 3; i++) routes.add(mapping(source, 1, 0));

        var editor = new ShapeEditor(document, MappingAmounts.capture(source));
        // Read the graph directly because the multi-target panel also builds a themed button.
        var graphField = ShapeEditor.class.getDeclaredField("graph");
        graphField.setAccessible(true);
        var graph = (dwF) graphField.get(editor);
        graph.beI(0, 0, 230, 158);
        double x = 129.5, y = 42; // halfway across the graph at +50%
        click(graph, x, y, 0);
        near(0, routes.get(1).byf());
        click(graph, x, y, 1);
        near(0.5, routes.get(1).byf());
        click(graph, x, y, 2);
        near(0.5, routes.get(1).byf());
        click(graph, x, y, 0);
        near(0.5, routes.get(1).byf());
        click(graph, x, y, 1);
        for (var route : routes) near(0, route.byf());
    }

    private static dtt pointerPress(dwF graph, double x, double y, int clickIndex) throws Exception {
        var start = graph.getClass().getMethod("Gef", eqw.class, double.class, double.class, eqv.class, int.class);
        start.setAccessible(true);
        return (dtt) start.invoke(graph, eqw.beI, x, y, eqv.Gef(0), clickIndex);
    }

    private static void click(dwF graph, double x, double y, int clickIndex) throws Exception {
        var gesture = pointerPress(graph, x, y, clickIndex);
        if (gesture == null) return;
        // Keep the secondary button held so the native release does not consult the absent window dispatcher.
        gesture.beI(new dLg(graph, null, 0, eqv.Gef(0), true, eqA.Gef(eqw.Gef),
                x, y, 0, 0, 0, 0, 0, 0, eqw.beI, clickIndex, false, false, 0));
    }

    private static ssE source(List<MappingFixture> mappings) {
        var array = new AAN(null, null) {
            @Override public int Gef() { return mappings.size(); }
            @Override public ytz beI(int index) { return mappings.get(index); }
        };
        return proxy(ssE.class, Map.of("cCV", array));
    }

    private static MappingFixture mapping(ssE source, double limit, double amount) {
        return new MappingFixture(source, destination(limit), amount);
    }

    private static ijY destination(double limit) {
        return proxy(ijY.class, Map.of("bT_", proxy(NSu.class, Map.of("y3f", limit)),
                "unz", proxy(Wrh.class, Map.of()), "PJ3", false));
    }

    private static <T> T proxy(Class<T> type, Map<String, Object> values) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (instance, method, args) -> {
            if (method.getParameterCount() == 0 && values.containsKey(method.getName())) return values.get(method.getName());
            throw new AssertionError("Unexpected native fixture call " + method);
        }));
    }

    private static void near(double expected, double actual) {
        if (!Double.isFinite(actual) || Math.abs(expected - actual) > 1e-12) {
            throw new AssertionError("Expected " + expected + ", got " + actual);
        }
    }

    private static void expectFailure(Runnable run, String message) {
        try { run.run(); }
        catch (IllegalStateException expected) {
            if (message.equals(expected.getMessage())) return;
            throw expected;
        }
        throw new AssertionError("Expected failure " + message);
    }
}
