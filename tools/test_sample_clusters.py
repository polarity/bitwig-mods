"""Run Sample Clusters' host-independent browser contracts and optional package checks."""

import argparse
import os
from pathlib import Path
import subprocess
import tempfile
from zipfile import ZipFile


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--jdk-bin", type=Path, required=True)
    parser.add_argument("--package", type=Path)
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[1]
    source = root / "sample-clusters/src/com/bitwig/mods/sampleclusters"
    models = ("Galaxy", "Sound", "SoundMap", "MapLayout", "Filters", "Pitch", "SampleFeedback",
              "SampleFacts", "SampleColumns", "SamplePack", "SampleAudio", "ScanProgress")
    with tempfile.TemporaryDirectory(prefix="sample-clusters-contracts-") as temporary:
        classes = Path(temporary)
        tests = sorted((root / "sample-clusters/tests").glob("*.java"))
        subprocess.run([args.jdk_bin / "javac", "--release", "21", "-encoding", "UTF-8",
                        "-d", classes, *(source / f"{name}.java" for name in models), *tests], check=True)
        for test in tests:
            inputs = [root / "sample-clusters/package/demo"] if test.stem == "DemoMapCheck" else []
            subprocess.run([args.jdk_bin / "java", "-cp", classes,
                            f"com.bitwig.mods.sampleclusters.{test.stem}", *inputs], check=True)
        if args.package:
            with ZipFile(args.package) as package:
                helper_name = next(name for name in package.namelist() if name.endswith("/helper.jar"))
                helper = classes / "helper.jar"
                helper.write_bytes(package.read(helper_name))
                for name in package.namelist():
                    if name.startswith("sample-clusters/demo/"):
                        package.extract(name, classes)
            # Exercise the actual shipped Galaxy implementation and its bundled descriptors.
            subprocess.run([args.jdk_bin / "java", "-cp", os.pathsep.join(map(str, [helper, classes])),
                            "com.bitwig.mods.sampleclusters.DemoMapCheck", classes / "sample-clusters/demo"], check=True)
            with ZipFile(helper) as jar:
                for name in ("SampleColumns", "SamplePack", "PackInsertion", "SampleBrowserHost$ExpandedWindow"):
                    assert f"com/bitwig/mods/sampleclusters/{name}.class" in jar.namelist(), name
            outer = subprocess.check_output([args.jdk_bin / "javap", "-c", "-p", "-cp", helper,
                                            "com.bitwig.mods.sampleclusters.SampleBrowserHost"], text=True)
            # dev.24 passed preparation but the direct call to protected dvv.XhI crashed the host.
            assert "dvv.XhI" not in outer and "dvv.BBg" not in outer, "Protected dialog setup must stay in the subclass"
            assert "ExpandedWindow.iz_" not in outer, "Docking must close the native window before disposing its contents"
            inner = subprocess.check_output([args.jdk_bin / "javap", "-c", "-p", "-cp", helper,
                                            "com.bitwig.mods.sampleclusters.SampleBrowserHost$ExpandedWindow"], text=True)
            assert "implements aEp" in inner, "Floating project dialogs must implement the native owning-project contract"
            assert "SampleMap.Gef" in inner, "Expanded-window Escape must reach the browser's pending dialog"
            browser = subprocess.check_output([args.jdk_bin / "javap", "-p", "-cp", helper,
                                               "com.bitwig.mods.sampleclusters.SampleMap"], text=True)
            ui = subprocess.check_output([args.jdk_bin / "javap", "-p", "-cp", helper,
                                          "com.bitwig.mods.sampleclusters.SampleMap$SampleUi"], text=True)
            # A hidden scroll-frame child stayed 0x0 and crashed the native caret updater on focus.
            assert "edN searchField;" in browser and "edN columnSearch;" in ui, "Search editors require direct native bounds"
            print("SAMPLE_CLUSTERS_PACKAGE_CONTRACTS_OK")
    print("SAMPLE_CLUSTERS_CONTRACTS_OK")


if __name__ == "__main__":
    main()
