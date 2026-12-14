"""Packaged Recut timeout/cancellation/transaction tripwires for Windows 6.1.7."""

from recipe_lab_native_contracts import Bytecode, ContractFailure, disassemble, RECOVERY

OWNER = "com/bitwig/mods/recipelab/NativeRecut$Run"


def check(run, job):
    code = Bytecode(run, OWNER)
    # Native job has a label beI() and the completion beI(boolean, String).
    # Rename only the exact label header before the strict method parser.
    native = Bytecode(job.replace("public java.lang.String beI();", "public java.lang.String label();"), OWNER + "$1")
    passed = []

    def require(ok, name):
        if not ok:
            raise ContractFailure(name, "Recut native boundary changed")
        passed.append(name)

    worker = code.method("worker")
    require(worker.contains("CompletableFuture.orTimeout:") and worker.contains("long 30l")
            and worker.contains("TimeUnit.SECONDS"), "recut-worker-timeout")
    continuations = [m for m in code.methods.values() if m.name.startswith("lambda$worker$") and m.contains("java/util/function/Consumer.accept:")]
    require(len(continuations) == 1, "recut-worker-single-continuation")
    paths = code.paths(worker, continuations[0])
    require(bool(paths) and all(any(m.contains("Method dispatch:") for m in p)
                               and any(m.contains(RECOVERY + "ifPending:") for m in p) for p in paths),
            "recut-worker-pending-queue")
    require("volatile boolean cancelled;" in job and native.method("iMb").contains("putfield")
            and native.method("iMb").contains("cancelled:Z")
            and native.method("iMb").contains("lKW.iMb:"), "recut-native-cancel")
    completion = native.method("beI").body
    require(0 <= completion.find("cancelled:Z") < completion.find("CancellationException") < completion.find("dispatch:"),
            "recut-cancel-before-worker")
    placers = [m for m in code.methods.values() if m.contains("NativeReverse.addAudio:")]
    require(len(placers) == 1, "recut-single-placement")
    paths = code.paths(code.method("commit"), placers[0])
    require(bool(paths) and all(any(m.contains("NativeSweep.transaction:") for m in p) for p in paths),
            "recut-placement-transaction")
    require(0 <= placers[0].body.find("NativeReverse.addAudio:") < placers[0].body.find("Clip.setIsMuted:"),
            "recut-placement-before-muting")
    require(code.method("commit").body.find("NativeSweep.transaction:") < code.method("commit").body.find("CompletableFuture.complete:"),
            "recut-success-after-transaction")
    return passed


def check_packaged(jdk_bin, helper):
    run = disassemble(jdk_bin, helper, OWNER)
    job = disassemble(jdk_bin, helper, OWNER + "$1")
    checks = check(run, job)
    code = Bytecode(run, OWNER)
    guard = next(m for m in code.methods.values() if m.name.startswith("lambda$worker$") and m.contains(RECOVERY + "ifPending:"))
    mutations = [
        ("recut-worker-timeout", run.replace("CompletableFuture.orTimeout:", "CompletableFuture.noTimeout:"), job),
        ("recut-worker-pending-queue", run.replace(guard.body, guard.body.replace(RECOVERY + "ifPending:", RECOVERY + "unguarded:")), job),
        ("recut-native-cancel", run, job.replace("volatile boolean cancelled;", "boolean cancelled;")),
        ("recut-placement-transaction", run.replace("NativeSweep.transaction:", "NativeSweep.noTransaction:"), job),
    ]
    for expected, changed_run, changed_job in mutations:
        assert changed_run != run or changed_job != job, expected
        try:
            check(changed_run, changed_job)
        except ContractFailure as failure:
            if failure.code != expected:
                raise AssertionError((expected, failure.code)) from failure
        else:
            raise AssertionError("Missed Recut regression: " + expected)
    print(f"RECUT_NATIVE_CONTRACTS_OK checks={len(checks)} rejected_mutations={len(mutations)}", flush=True)
