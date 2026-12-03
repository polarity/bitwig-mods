"""Tripwire for the observed missing named-slot traversal in native Chain adapters."""

from recipe_lab_native_contracts import Bytecode, ContractFailure, disassemble

OWNER = "com/bitwig/mods/recipelab/NativeFx"


def check(text):
    chain = Bytecode(text, OWNER).method("chain")
    if not chain.contains("device/utt.iUU:()") or not chain.contains("device/utt.iUU:(Ljava/lang/String;"):
        raise ContractFailure("fx-named-chain-slots", "Native Chain requires traversal of named slot banks")


def check_packaged(jdk_bin, helper):
    text = disassemble(jdk_bin, helper, OWNER)
    check(text)
    mutated = text.replace("device/utt.iUU:", "device/utt.missingSlot:")
    assert mutated != text
    try:
        check(mutated)
    except ContractFailure as failure:
        assert failure.code == "fx-named-chain-slots"
    else:
        raise AssertionError("Missed named Chain slot regression")
    print("FX_NATIVE_CONTRACTS_OK checks=1 rejected_mutations=1", flush=True)
