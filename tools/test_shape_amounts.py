"""Exercise Shape Amounts against the helper and classes prepared by Patchbay."""

import os
from pathlib import Path
import subprocess


def run_tests(jdk_bin, bitwig_bin, modkit_jar, compile_jar, prepared_root):
    suffix = ".exe" if os.name == "nt" else ""
    java = jdk_bin / ("java" + suffix)
    javac = jdk_bin / ("javac" + suffix)
    runtime = prepared_root / "loader/mod-runtime"
    helper = runtime / "helper.jar"
    signatures = prepared_root / "shape-test-signatures.jar"
    classes = prepared_root / "shape-test-classes"
    bitwig = bitwig_bin / "bitwig.jar"
    libs = bitwig_bin / "libs.jar"
    sources = Path(__file__).resolve().parent.parent / "shape-amounts/test"

    def classpath(*paths):
        return os.pathsep.join(map(str, paths))

    subprocess.run([java, "-jar", modkit_jar, "compile-jar", helper, signatures], check=True)
    subprocess.run([javac, "--release", "21", "-encoding", "UTF-8", "-proc:none", "-d", classes,
                    "-cp", classpath(compile_jar, signatures, libs), *sorted(sources.glob("*.java"))], check=True)
    subprocess.run([java, "-jar", modkit_jar, "finish", classes, prepared_root / "shape-test-hooks.json",
                    bitwig, libs, helper], check=True)
    subprocess.run([java, "-ea:com.bitwig.mods.shapeamounts...", "-Djava.awt.headless=true",
                    "-DinstallationRoot=" + str(bitwig_bin.parent),
                    "-cp", classpath(classes, runtime / "deep-verify-replacements.jar", helper, bitwig, libs),
                    "com.bitwig.mods.shapeamounts.ShapeAmountsTests", prepared_root / "undo-test"], check=True, timeout=60)
