"""Verify native entry points use the host-independent IPC and paging policies."""

from recipe_lab_native_contracts import ContractFailure, disassemble


def check(picker, dialog, panel):
    if "PresetProcess.argument:" not in picker or "PresetProcess.choose:" not in picker:
        raise ContractFailure("chooser-parent-ipc", "Picker must use encoded arguments and bounded child communication")
    if "PresetProcess.argumentPath:" not in dialog:
        raise ContractFailure("chooser-child-ipc", "Chooser must decode the initial Unicode-safe path")
    if not all(token in panel for token in ("TextPages.at:", "TextPages.next:", "TextPages.previous:")):
        raise ContractFailure("text-page-policy", "Native paging must use tested clamping and page steps")


def check_packaged(jdk_bin, helper):
    prefix = "com/bitwig/mods/recipelab/"
    texts = [disassemble(jdk_bin, helper, prefix + name) for name in ("PresetPicker", "PresetDialogMain", "LabPanel")]
    check(*texts)
    for index, old, expected in ((0, "PresetProcess.argument:", "chooser-parent-ipc"),
                                 (1, "PresetProcess.argumentPath:", "chooser-child-ipc"),
                                 (2, "TextPages.at:", "text-page-policy")):
        mutated = texts.copy()
        mutated[index] = mutated[index].replace(old, "Missing.policy:")
        assert mutated[index] != texts[index]
        try:
            check(*mutated)
        except ContractFailure as failure:
            assert failure.code == expected, failure
        else:
            raise AssertionError("Missed IPC/paging regression: " + expected)
    print("OFFLINE_POLICY_CONTRACTS_OK checks=3 rejected_mutations=3", flush=True)
