"""Check packaged Recipe Lab native contracts, planners, WAV processing and recovery without a live project."""

import argparse
from pathlib import Path
import subprocess
import tempfile
from zipfile import ZipFile
from recipe_lab_native_contracts import check_packaged


def run_tests(jdk_bin, bitwig_bin, package):
    repo = Path(__file__).resolve().parent.parent
    with tempfile.TemporaryDirectory(prefix="recipe-lab-tests-") as temporary:
        root = Path(temporary)
        with ZipFile(package) as archive:
            for name in ("helper.jar", "recipes/sweep.json", "recipes/low-pass-rhythm.json", "recipes/reverse-reverb.json"):
                path = root / Path(name).name
                path.write_bytes(archive.read("recipe-lab/" + name))
        check_packaged(jdk_bin, root / "helper.jar")
        classes = root / "classes"
        classes.mkdir()
        classpath = f"{root / 'helper.jar'};{Path(bitwig_bin) / 'libs.jar'}"
        subprocess.run([str(Path(jdk_bin) / "javac.exe"), "--release", "21", "-cp", classpath,
                        "-d", str(classes), str(repo / "recipe-lab/test/RecipePlanTest.java"), str(repo / "recipe-lab/test/WaveCheckTest.java"),
                        str(repo / "recipe-lab/test/RunStatusTest.java"), str(repo / "recipe-lab/test/RunRecoveryTest.java"), str(repo / "recipe-lab/test/RestoredOwnershipTest.java"), str(repo / "recipe-lab/test/PreparationGuardTest.java"), str(repo / "recipe-lab/test/RhythmPlanTest.java"), str(repo / "recipe-lab/test/ReverseAudioTest.java")], check=True)
        subprocess.run([str(Path(jdk_bin) / "java.exe"), "-cp", f"{classes};{classpath}",
                        "com.bitwig.mods.recipelab.RecipePlanTest", str(root / "sweep.json")], check=True)
        subprocess.run([str(Path(jdk_bin) / "java.exe"), "-cp", f"{classes};{classpath}",
                        "com.bitwig.mods.recipelab.RhythmPlanTest", str(root / "low-pass-rhythm.json")], check=True)
        subprocess.run([str(Path(jdk_bin) / "java.exe"), "-cp", f"{classes};{classpath}",
                        "com.bitwig.mods.recipelab.WaveCheckTest"], check=True)
        subprocess.run([str(Path(jdk_bin) / "java.exe"), "-cp", f"{classes};{classpath}",
                        "com.bitwig.mods.recipelab.ReverseAudioTest", str(root / "reverse-reverb.json")], check=True)
        subprocess.run([str(Path(jdk_bin) / "java.exe"), "-cp", f"{classes};{classpath}",
                        "com.bitwig.mods.recipelab.RunStatusTest"], check=True)

        subprocess.run([str(Path(jdk_bin) / "java.exe"), "-cp", f"{classes};{classpath}",
                        "com.bitwig.mods.recipelab.RunRecoveryTest"], check=True)

        subprocess.run([str(Path(jdk_bin) / "java.exe"), "-cp", f"{classes};{classpath}",
                        "com.bitwig.mods.recipelab.RestoredOwnershipTest"], check=True)

        subprocess.run([str(Path(jdk_bin) / "java.exe"), "-cp", f"{classes};{classpath}",
                        "com.bitwig.mods.recipelab.PreparationGuardTest"], check=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    for argument in ("jdk-bin", "bitwig-bin", "package"):
        parser.add_argument("--" + argument, required=True, type=Path)
    args = parser.parse_args()
    run_tests(args.jdk_bin, args.bitwig_bin, args.package)
