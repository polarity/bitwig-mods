"""Run Multi Bus EQ's identity, storage and packaged UI checks without starting Bitwig."""
import argparse
import json
import os
import re
from pathlib import Path
import subprocess
import tempfile
from zipfile import ZipFile


def check_hook_scope(package):
    with ZipFile(package) as archive:
        manifest = json.loads(archive.read("multi-bus-eq/mod.json"))
    ids = {"read-connections", "edit-connections", "restore-connections", "initialize-connections",
           "observe-connections", "unobserve-connections"}
    hooks = {hook["id"]: hook for hook in manifest["hooks"] if hook["id"] in ids}
    if set(hooks) != ids:
        raise AssertionError("All six project-storage hooks must be present")
    for hook in hooks.values():
        target = manifest["targets"][hook["target"]]
        if target["owner"] != "com/bitwig/flt/document/core/master/Ljp":
            raise AssertionError("Project storage must not replace shared string-descriptor calls: " + hook["id"])
    for hook_id in ("restore-pairs-after-initialize",):
        hook = next(h for h in manifest["hooks"] if h["id"] == hook_id)
        target = manifest["targets"][hook["target"]]
        if target["owner"] != "com/bitwig/flt/document/core/master/g2L" or hook["transform"] != "INSERT_BEFORE_FINAL_RETURN":
            raise AssertionError("Restored listeners must bind after native project initialization: " + hook_id)
    print("MULTI_BUS_EQ_HOOK_SCOPE_OK checks=8", flush=True)


def method_instructions(disassembly, name):
    """Return one no-argument method's javap output, excluding neighboring methods."""
    match = re.search(r"^  [^\n]* " + re.escape(name) + r"\(\);\n    Code:\n(.*?)(?=\n\s*\n|\n\})",
                      disassembly, re.MULTILINE | re.DOTALL)
    if not match:
        raise AssertionError(f"Missing packaged layout method {name}()")
    return match.group(1)


def check_dialog_content(jdk_bin, package):
    """Inspect the packaged bytecode, where Java has already resolved overloads."""
    suffix = ".exe" if os.name == "nt" else ""
    with tempfile.TemporaryDirectory(prefix="multi-bus-eq-dialog-") as folder:
        helper = Path(folder) / "helper.jar"
        with ZipFile(package) as archive:
            helper.write_bytes(archive.read("multi-bus-eq/helper.jar"))
        def disassemble(name):
            return subprocess.run([jdk_bin / ("javap" + suffix), "-c", "-p", "-classpath", helper,
                                   "com.bitwig.mods.multibuseq." + name],
                                  check=True, capture_output=True, text=True).stdout

        bytecode = disassemble("EqWindow")
        stack = disassemble("EqWindow$PanelStack")
        selection = disassemble("NativeModel")
        label = disassemble("EqWindow$PlainText")
        workspace = disassemble("EqWindow$Workspace") if 'EqWindow$Workspace."<init>":' in bytecode else None
    # Modkit finish restores native names: dve is the 6.1.4 native Widget class.
    calls = re.findall(r"// Method (?:[\w/$]+\.)?IwV:\((L(?:bitwig/obf/)?(?:dve|dWb);)\)V", bytecode)
    if calls != ["Ldve;"] and calls != ["Lbitwig/obf/dve;"]:
        raise AssertionError("Dialog must attach content via IwV(dve), never the Hide-button builder IwV(dWb): " + repr(calls))
    if not re.search(r"extends (?:bitwig\.obf\.)?dWc\s*\{", stack):
        raise AssertionError("Manually positioned panels require a generic container, not box hit-test caches")
    for container, code in (("graph stack", stack), ("workspace", workspace)):
        if code is None:
            raise AssertionError("EQ window lacks the bounded sidebar/editor layout (dev.10 regression)")
        layout = method_instructions(code, "iK_")
        if not all(re.search(r"// Method (?:[\w/$]+\.)?" + name + r":\(\)J", layout) for name in ("Sxo", "yiX")):
            raise AssertionError(f"The {container} layout must read both pixel dimensions")
        if re.search(r"// Method (?:[\w/$]+\.)?(?:pvS|ASH):\(\)J", layout):
            raise AssertionError(f"The {container} passes device-pixel bounds. Check logical size getters.")
    if not re.search(r"// Method (?:[\w/$]+\.)?mL_:\(\)Lcom/bitwig/base/geom/tfK;\s+\d+: areturn",
                     method_instructions(stack, "iH_")):
        raise AssertionError("Use the graph minimum as its preferred size. The old preference clipped band 5.")
    if not re.search(r"extends (?:bitwig\.obf\.)?dve\s*\{", label):
        raise AssertionError("Plain text must use a painting widget, not a structural container")
    if not re.search(r"boolean iO_\(\);\s+Code:\s+0: iconst_1\s+1: ireturn", stack):
        raise AssertionError("The graph container must opt into painting its black background")
    print("MULTI_BUS_EQ_DIALOG_CONTENT_OK checks=10", flush=True)
    tick = method_instructions(bytecode, "tick")
    if re.search(r"// Method (?:[\w/$]+\.)?(?:refresh|discover|buses|equalizers):", tick):
        raise AssertionError("The editor timer must not trigger periodic device discovery")
    print("MULTI_BUS_EQ_NO_TIMER_DISCOVERY_OK", flush=True)
    for operation in ("createNativeDevice", "addDevice", "removeDevice"):
        if re.search(r"[./]" + operation + r":", selection):
            raise AssertionError("EQ selection must not alter the device chain: " + operation)
    print("MULTI_BUS_EQ_SELECTION_ONLY_OK checks=3", flush=True)


def run_tests(jdk_bin, bitwig_bin, package=None):
    repo = Path(__file__).resolve().parent.parent
    suffix = ".exe" if os.name == "nt" else ""
    with tempfile.TemporaryDirectory(prefix="multi-bus-eq-tests-") as folder:
        classes = Path(folder) / "classes"
        libraries = bitwig_bin / "libs.jar"
        subprocess.run([jdk_bin / ("javac" + suffix), "--release", "21", "-encoding", "UTF-8", "-proc:none",
                        "-cp", libraries, "-d", classes,
                        repo / "multi-bus-eq/src/com/bitwig/mods/multibuseq/Connections.java",
                        repo / "multi-bus-eq/test/ConnectionTests.java"], check=True)
        subprocess.run([jdk_bin / ("java" + suffix), "-ea", "-cp", str(classes) + os.pathsep + str(libraries),
                        "com.bitwig.mods.multibuseq.ConnectionTests"], check=True, timeout=30)
    if package is not None:
        check_hook_scope(package)
        check_dialog_content(jdk_bin, package)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--jdk-bin", type=Path, required=True)
    parser.add_argument("--bitwig-bin", type=Path, required=True)
    parser.add_argument("--package", type=Path, help="Check storage hooks, device selection and layout in this ZIP")
    args = parser.parse_args()
    run_tests(args.jdk_bin, args.bitwig_bin, args.package)
