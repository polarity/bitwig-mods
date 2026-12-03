"""Bounded bytecode contracts for Recipe Lab's Windows 6.1.7 native adapters.

Inspect the finished helper, including compiler-resolved overloads and lambda
targets. These are regression tripwires, not a proof of native transactions.
"""

from dataclasses import dataclass
from pathlib import Path
import os
import re
import subprocess


OWNER = "com/bitwig/mods/recipelab/NativeReverse$Run"
RECOVERY = "com/bitwig/mods/recipelab/RunRecovery."
GROUP = "com/bitwig/flt/document/core/master/GJy."
TRACK = "Lcom/bitwig/flt/document/core/master/sJU;"


class ContractFailure(AssertionError):
    def __init__(self, code, message):
        self.code = code
        super().__init__(f"{code}: {message}")


@dataclass
class Method:
    name: str
    body: str

    def contains(self, text):
        return text in self.body


class Bytecode:
    def __init__(self, text, owner=OWNER):
        self.owner = owner
        headers = list(re.finditer(r"^  ([^\n]+\([^\n]*\)(?: throws [^\n]+)?);\n    descriptor: ([^\n]+)\n", text, re.M))
        self.methods = {}
        for i, header in enumerate(headers):
            name = header[1].split("(")[0].split()[-1]
            end = headers[i + 1].start() if i + 1 < len(headers) else text.find("\n}", header.end())
            if name in self.methods:
                raise ContractFailure("bytecode-shape", f"Unexpected overloaded adapter method {name}")
            self.methods[name] = Method(name, text[header.end():end])
        self.targets = {}
        bootstrap = text.partition("BootstrapMethods:\n")[2].partition("InnerClasses:")[0]
        blocks = list(re.finditer(r"^  (\d+): #", bootstrap, re.M))
        for i, block in enumerate(blocks):
            end = blocks[i + 1].start() if i + 1 < len(blocks) else len(bootstrap)
            self.targets[int(block[1])] = re.findall(r"REF_invoke\w+ " + re.escape(owner) + r"\.([\w$]+):", bootstrap[block.start():end])
        if not self.methods or not self.targets:
            raise ContractFailure("bytecode-shape", "Missing methods or lambda bootstrap targets")

    def method(self, name):
        if name not in self.methods:
            raise ContractFailure("bytecode-shape", f"Missing adapter method {name}")
        return self.methods[name]

    def children(self, method):
        dynamic = re.findall(r"// InvokeDynamic #(\d+):", method.body)
        children = [name for index in dynamic for name in self.targets.get(int(index), [])]
        # javap omits the owner for calls within the current class.
        for match in re.finditer(r"// Method ([\w/$]+(?:\.[\w$]+)?):", method.body):
            reference = match[1]
            if "." not in reference and "/" not in reference:
                children.append(reference)
            elif reference.startswith(self.owner + "."):
                children.append(reference[len(self.owner) + 1:])
        return [self.method(name) for name in dict.fromkeys(children)]

    def paths(self, start, end, seen=()):
        if start.name in seen:
            return []
        if start.name == end.name:
            return [[start]]
        return [[start] + path for child in self.children(start)
                for path in self.paths(child, end, seen + (start.name,))]


def check(text):
    """Return passed contract IDs; raise a named failure on the first regression."""
    code = Bytecode(text)
    passed = []

    def require(condition, identifier, message):
        if not condition:
            raise ContractFailure(identifier, message)
        passed.append(identifier)

    removers = [m for m in code.methods.values() if m.contains(GROUP + "Gef:(" + TRACK)]
    require(len(removers) == 1, "track-removal-owner", "Exactly one placement callback must remove owned work")
    removal = removers[0]
    calls = re.findall(re.escape(GROUP) + r"(Gef|beI):(\([^\n ]+)", removal.body)
    expected = [("Gef", f"({TRACK})V"), ("Gef", f"({TRACK}Z)V")]
    require(calls == expected, "track-removal-overloads", "Use the ordered sJU Gef pair; beI targets unrelated lists")
    require(re.search(r"iconst_1\s+\d+: invokevirtual[^\n]*" + re.escape(GROUP + "Gef:(" + TRACK + "Z)V"), removal.body) is not None,
            "track-removal-flag", "Persistent main-track removal must receive true")
    require(0 <= removal.body.find("NativeReverse.addAudio:") < removal.body.find(GROUP + "Gef:"),
            "placement-before-cleanup", "Populate the destination before removing work in the same transaction callback")
    paths = code.paths(code.method("captureAndCommit"), removal)
    require(bool(paths) and all(any(m.contains("NativeSweep.transaction:") for m in p) for p in paths),
            "placement-transaction", "Removal must be reached through the native transaction boundary")

    sinks = [m for m in code.methods.values() if re.search(r"getfield[^\n]*// Field report:", m.body)]
    require(len(sinks) == 1 and sinks[0].name.startswith("lambda$publish$"),
            "report-single-sink", "Analysis workers must not access the panel report consumer directly")
    report_paths = code.paths(code.method("publish"), sinks[0])
    require(bool(report_paths) and all(any(m.contains("Method dispatch:") for m in p)
                                     and any(m.contains(RECOVERY + "ifPending:") for m in p) for p in report_paths),
            "report-pending-queue", "Every publication path needs document dispatch and the original run's pending guard")

    analyses = [m for m in code.methods.values() if m.contains("ReverseAudio.analyze:")]
    require(len(analyses) == 1 and analyses[0].body.count("Method publish:") == 2,
            "analysis-publication", "Analysis and prepared media must publish through the guarded entry point")
    analysis = analyses[0].body
    guard = re.search(r"CompletableFuture.isDone:\(\)Z\s+\d+: ifeq\s+(\d+)", analysis)
    reverse = re.search(r"^\s+(\d+): invokestatic[^\n]*ReverseAudio.reverse:", analysis, re.M)
    expired_throw = re.search(r"^\s+(\d+): athrow", analysis[guard.end():], re.M) if guard else None
    require(guard is not None and reverse is not None and int(guard[1]) <= int(reverse[1])
            and expired_throw is not None and int(expired_throw[1]) < int(guard[1]),
            "expired-analysis-stop", "Expired analysis must throw before preparing reversed media")

    capture = code.method("captureAndCommit")
    require(capture.contains(RECOVERY + "timeout:") and capture.contains("long 30l")
            and capture.contains("TimeUnit.SECONDS") and capture.contains("master/oIf.beI:"),
            "capture-timeout", "State capture needs its bounded native timeout")
    callbacks = [m for m in code.children(capture) if m.name.startswith("lambda$captureAndCommit$")
                 and code.paths(m, removal)]
    require(bool(callbacks) and all(any(m.contains(RECOVERY + "ifPending:") for m in path)
                                   for callback in callbacks for path in code.paths(callback, removal)),
            "capture-pending", "Late captured state must not reach placement without a pending guard")
    start = code.method("start")
    require(start.contains(RECOVERY + "recover:") and any(m.name == "disableWork" for m in code.children(start)),
            "recovery-attached", "Asynchronous failure must retain the owned-work recovery boundary")
    return passed


def disassemble(jdk_bin, helper, owner=OWNER):
    executable = Path(jdk_bin) / ("javap.exe" if os.name == "nt" else "javap")
    return subprocess.run([executable, "-v", "-c", "-p", "-classpath", helper, owner.replace("/", ".")],
                          check=True, capture_output=True, text=True, timeout=30).stdout


def check_packaged(jdk_bin, helper):
    text = disassemble(jdk_bin, helper)
    checks = check(text)
    # Mutate the real disassembly. Confirm each tripwire rejects a concrete old
    # failure shape, rather than only confirming that today's helper passes.
    mutations = [
        ("track-removal-overloads", text.replace(GROUP + "Gef:(" + TRACK + "Z)V", GROUP + "beI:(" + TRACK + "Z)V")),
        ("track-removal-overloads", text.replace(GROUP + "Gef:(" + TRACK + ")V", GROUP + "beI:(LPiT;Z)V")),
        ("track-removal-flag", re.sub(r"iconst_1(\s+\d+: invokevirtual[^\n]*" + re.escape(GROUP + "Gef:(" + TRACK + "Z)V") + ")", r"iconst_0\1", text)),
    ]
    # Target method bodies, not constant-pool declarations or lambda ordinals.
    code = Bytecode(text)
    report_guard = next(m for m in code.methods.values() if m.name.startswith("lambda$publish$") and m.contains(RECOVERY + "ifPending:"))
    mutations.append(("report-pending-queue", text.replace(report_guard.body, report_guard.body.replace(RECOVERY + "ifPending:", RECOVERY + "unguarded:"))))
    analysis = next(m for m in code.methods.values() if m.contains("ReverseAudio.analyze:"))
    mutations.append(("expired-analysis-stop", text.replace(analysis.body, analysis.body.replace("CompletableFuture.isDone:", "CompletableFuture.isCancelled:"))))
    capture_guard = next(m for m in code.methods.values() if m.name.startswith("lambda$captureAndCommit$") and m.contains(RECOVERY + "ifPending:"))
    mutations.append(("capture-pending", text.replace(capture_guard.body, capture_guard.body.replace(RECOVERY + "ifPending:", RECOVERY + "unguarded:"))))
    for expected, mutated in mutations:
        if mutated == text:
            raise AssertionError(f"Mutation did not alter bytecode: {expected}")
        try:
            check(mutated)
        except ContractFailure as error:
            if error.code != expected:
                raise AssertionError(f"Mutation {expected} failed for unrelated reason {error}") from error
        else:
            raise AssertionError(f"Native regression went undetected: {expected}")
    print(f"REVERSE_NATIVE_CONTRACTS_OK checks={len(checks)} rejected_mutations={len(mutations)}", flush=True)
    from recipe_lab_recut_contracts import check_packaged as check_recut
    check_recut(jdk_bin, helper)
