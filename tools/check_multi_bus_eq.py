"""Import/prepare a Multi Bus EQ ZIP and check its native schema/curve contracts offline."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import subprocess
from check_package import check_packages
from test_multi_bus_eq import run_tests


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("package", "patchbay-release", "jdk-bin", "bitwig-bin", "map-directory", "out"):
        parser.add_argument("--" + name, type=Path, required=True)
    parser.add_argument("--native-contracts", action="store_true", help="Requires the Windows 6.1.4 SDK reference")
    parser.add_argument("--companion-package", type=Path, action="append", default=[],
                        help="Prepare together with another mod ZIP, e.g. the installed Lock States release")
    parser.add_argument("--selection-from", type=Path,
                        help="Stage the exact installed mod_ids from a Patchbay session.json in the isolated check")
    args = parser.parse_args()
    run_tests(args.jdk_bin, args.bitwig_bin, args.package)
    selected = ()
    if args.selection_from:
        selected = json.loads(args.selection_from.read_text(encoding="utf-8"))["mod_ids"].split(",")
    root = check_packages([args.package, *args.companion_package], patchbay_release=args.patchbay_release, jdk_bin=args.jdk_bin,
                          bitwig_bin=args.bitwig_bin, map_directory=args.map_directory, out=args.out,
                          additional_mods=selected)
    if args.native_contracts:
        run_native_tests(args, root)
    print("MULTI_BUS_EQ_PACKAGE_OK", root, flush=True)


def run_native_tests(args, root):
    if hashlib.sha256((args.bitwig_bin / "bitwig.jar").read_bytes()).hexdigest() != (
            "5c38187eebe14ce7e5fdaa9d8f1eac0e9b2a34116f57d6a854cef7a31f2845c0"):
        raise ValueError("Native contract tests require the Windows 6.1.4 SDK reference JAR")
    suffix = ".exe" if os.name == "nt" else ""
    java = args.jdk_bin / ("java" + suffix)
    kit = args.patchbay_release / "modkit/bml-modkit.jar"
    runtime = root / "loader/mod-runtime"
    helper = runtime / "helper.jar"
    compile_jar = root / "native-compile.jar"
    helper_stubs = root / "helper-signatures.jar"
    libraries = args.bitwig_bin / "libs.jar"
    for original, output in [(args.bitwig_bin / "bitwig.jar", compile_jar), (helper, helper_stubs)]:
        subprocess.run([java, "-jar", kit, "compile-jar", original, output], check=True)
    classes = root / "native-tests"
    source = Path(__file__).resolve().parent.parent / "multi-bus-eq/test/NativeContractTests.java"
    subprocess.run([args.jdk_bin / ("javac" + suffix), "--release", "21", "-encoding", "UTF-8", "-proc:none",
                    "-cp", os.pathsep.join(map(str, [compile_jar, helper_stubs, libraries])), "-d", classes, source], check=True)
    subprocess.run([java, "-jar", kit, "finish", classes, root / "native-tests-hooks.json",
                    args.bitwig_bin / "bitwig.jar", libraries, helper], check=True)
    classpath = os.pathsep.join(map(str, [classes, runtime / "deep-verify-replacements.jar", helper,
                                        args.bitwig_bin / "bitwig.jar", libraries, root / "loader/api/bml-api.jar"]))
    command = [java, "-ea:com.bitwig.mods.multibuseq...", "-Djava.awt.headless=true",
               "-DinstallationRoot=" + str(args.bitwig_bin.parent), "-cp", classpath,
               "com.bitwig.mods.multibuseq.NativeContractTests"]
    subprocess.run(command, check=True, timeout=45)


if __name__ == "__main__":
    main()
