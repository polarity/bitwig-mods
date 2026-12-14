"""Tripwire for using a save-time live-device backlink to inspect preset files."""

from recipe_lab_native_contracts import Bytecode, ContractFailure, disassemble

OWNER = "com/bitwig/mods/recipelab/NativePreset"


def check(text, callback):
    code = Bytecode(text, OWNER)
    inspect = code.method("inspect")
    if not inspect.contains("jTE.SQL:()") or inspect.contains("jTE.Bqk:()"):
        raise ContractFailure("preset-serialized-root", "Read the serialized preset model, not its nullable live-device backlink")
    if not any(m.contains("RunRecovery.ifPending:") for m in code.methods.values()):
        raise ContractFailure("preset-preflight-pending", "Preflight callback must stop expired runs")
    if not any(m.contains("RunRecovery.ifPending:") for m in Bytecode(callback, OWNER + "$1").methods.values()):
        raise ContractFailure("preset-load-pending", "Native completion must stop expired runs")
    if not any(m.contains("RunRecovery.timeout:") for m in code.methods.values()):
        raise ContractFailure("preset-load-timeout", "Native loading requires a document-queue timeout")
    if not inspect.contains("PresetPolicy.validate:") or not code.method("validateTree").contains("PresetPolicy.validate:"):
        raise ContractFailure("preset-tree-policy", "Serialized and loaded device trees must use the tested acceptance policy")
    if not inspect.contains("PresetPolicy.rejectMedia:"):
        raise ContractFailure("preset-media-policy", "Inspect media before inserting a preset")


def check_packaged(jdk_bin, helper):
    text = disassemble(jdk_bin, helper, OWNER)
    callback = disassemble(jdk_bin, helper, OWNER + "$1")
    check(text, callback)
    cases = [
        ("preset-serialized-root", "jTE.SQL:", "jTE.Bqk:", False),
        ("preset-preflight-pending", "RunRecovery.ifPending:", "RunRecovery.unguarded:", False),
        ("preset-load-pending", "RunRecovery.ifPending:", "RunRecovery.unguarded:", True),
        ("preset-load-timeout", "RunRecovery.timeout:", "RunRecovery.missingTimeout:", False),
        ("preset-tree-policy", "PresetPolicy.validate:", "PresetPolicy.unchecked:", False),
        ("preset-media-policy", "PresetPolicy.rejectMedia:", "PresetPolicy.unchecked:", False),
    ]
    for expected, old, new, child in cases:
        original = callback if child else text
        mutated = original.replace(old, new)
        assert mutated != original
        try:
            check(text if child else mutated, mutated if child else callback)
        except ContractFailure as failure:
            assert failure.code == expected, failure
        else:
            raise AssertionError("Missed preset regression: " + expected)
    print("PRESET_NATIVE_CONTRACTS_OK checks=6 rejected_mutations=6", flush=True)
