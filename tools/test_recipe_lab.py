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
            for name in ("helper.jar", "recipes/sweep.json", "recipes/low-pass-rhythm.json", "recipes/reverse-reverb.json", "recipes/drum-recut.json", "recipes/random-fx-cuts.json", "recipes/apply-preset.json"):
                path = root / Path(name).name
                path.write_bytes(archive.read("recipe-lab/" + name))
        check_packaged(jdk_bin, root / "helper.jar")
        from recipe_lab_fx_contracts import check_packaged as check_fx
        check_fx(jdk_bin, root / "helper.jar")
        from recipe_lab_preset_contracts import check_packaged as check_preset
        check_preset(jdk_bin, root / "helper.jar")
        from recipe_lab_offline_contracts import check_packaged as check_offline
        check_offline(jdk_bin, root / "helper.jar")
        classes = root / "classes"
        classes.mkdir()
        classpath = f"{root / 'helper.jar'};{Path(bitwig_bin) / 'libs.jar'}"
        subprocess.run([str(Path(jdk_bin) / "javac.exe"), "--release", "21", "-cp", classpath,
                        "-d", str(classes), str(repo / "recipe-lab/test/RecipePlanTest.java"), str(repo / "recipe-lab/test/WaveCheckTest.java"),
                        str(repo / "recipe-lab/test/RunStatusTest.java"), str(repo / "recipe-lab/test/RunRecoveryTest.java"), str(repo / "recipe-lab/test/RestoredOwnershipTest.java"), str(repo / "recipe-lab/test/PreparationGuardTest.java"), str(repo / "recipe-lab/test/RhythmPlanTest.java"), str(repo / "recipe-lab/test/ReverseAudioTest.java"), str(repo / "recipe-lab/test/RecutAudioTest.java"), str(repo / "recipe-lab/test/RandomFxPlanTest.java"), str(repo / "recipe-lab/test/PresetPlanTest.java"), str(repo / "recipe-lab/test/PresetIoTest.java"), str(repo / "recipe-lab/test/PresetProcessTest.java"), str(repo / "recipe-lab/test/TextPagesTest.java")], check=True)
        for test in ("PresetIoTest", "PresetProcessTest", "TextPagesTest"):
            subprocess.run([str(Path(jdk_bin) / "java.exe"), "-cp", f"{classes};{classpath}",
                            "com.bitwig.mods.recipelab." + test], check=True, timeout=45)
        bundled_java = Path(bitwig_bin).parent / "jre/bin/java.exe"
        if bundled_java.is_file():
            subprocess.run([str(bundled_java), "-cp", f"{classes};{classpath}",
                            "com.bitwig.mods.recipelab.PresetProcessTest"], check=True, timeout=45)
        # Execute a real broken cleanup, rather than only matching source text.
        mutation = root / "copy-cleanup-mutation"
        mutation.mkdir()
        source = (repo / "recipe-lab/src/com/bitwig/mods/recipelab/PresetFiles.java").read_text(encoding="utf-8")
        assert source.count("Files.deleteIfExists(destination);") == 1
        (mutation / "PresetFiles.java").write_text(source.replace("Files.deleteIfExists(destination);", "Files.size(destination);"), encoding="utf-8")
        subprocess.run([str(Path(jdk_bin) / "javac.exe"), "--release", "21", "-d", str(mutation), str(mutation / "PresetFiles.java")], check=True)
        broken = subprocess.run([str(Path(jdk_bin) / "java.exe"), "-cp", f"{mutation};{classes};{classpath}",
                                 "com.bitwig.mods.recipelab.PresetIoTest"], capture_output=True, timeout=45)
        assert broken.returncode != 0 and b"Partial write cleaned up" in broken.stderr, broken.stderr
        print("PRESET_COPY_MUTATION_OK rejected_mutations=1", flush=True)
        pages = (repo / "recipe-lab/src/com/bitwig/mods/recipelab/TextPages.java").read_text(encoding="utf-8")
        for label, old, new, expected in (
            ("short-viewport", "offset+viewport", "offset+Math.max(120,viewport)", b"No lines skipped"),
            ("stale-offset", "double offset=Math.max(0,Math.min(maximum,requested));", "double offset=requested;", b"Content shrink clamps stale offset"),
        ):
            target = root / label
            target.mkdir()
            assert pages.count(old) == 1
            (target / "TextPages.java").write_text(pages.replace(old, new), encoding="utf-8")
            subprocess.run([str(Path(jdk_bin) / "javac.exe"), "--release", "21", "-d", str(target), str(target / "TextPages.java")], check=True)
            broken = subprocess.run([str(Path(jdk_bin) / "java.exe"), "-cp", f"{target};{classes};{classpath}",
                                     "com.bitwig.mods.recipelab.TextPagesTest"], capture_output=True, timeout=45)
            assert broken.returncode != 0 and expected in broken.stderr, broken.stderr
        print("TEXT_PAGE_MUTATIONS_OK rejected_mutations=2", flush=True)
        subprocess.run([str(Path(jdk_bin) / "java.exe"), "-cp", f"{classes};{classpath}",
                        "com.bitwig.mods.recipelab.RecipePlanTest", str(root / "sweep.json")], check=True)
        subprocess.run([str(Path(jdk_bin) / "java.exe"), "-cp", f"{classes};{classpath}",
                        "com.bitwig.mods.recipelab.RhythmPlanTest", str(root / "low-pass-rhythm.json")], check=True)
        subprocess.run([str(Path(jdk_bin) / "java.exe"), "-cp", f"{classes};{classpath}",
                        "com.bitwig.mods.recipelab.WaveCheckTest"], check=True)
        subprocess.run([str(Path(jdk_bin) / "java.exe"), "-cp", f"{classes};{classpath}",
                        "com.bitwig.mods.recipelab.ReverseAudioTest", str(root / "reverse-reverb.json")], check=True)
        subprocess.run([str(Path(jdk_bin) / "java.exe"), "-cp", f"{classes};{classpath}",
                        "com.bitwig.mods.recipelab.RecutAudioTest", str(root / "drum-recut.json")], check=True)
        subprocess.run([str(Path(jdk_bin) / "java.exe"), "-cp", f"{classes};{classpath}",
                        "com.bitwig.mods.recipelab.RandomFxPlanTest", str(root / "random-fx-cuts.json")], check=True)
        subprocess.run([str(Path(jdk_bin) / "java.exe"), "-cp", f"{classes};{classpath}",
                        "com.bitwig.mods.recipelab.PresetPlanTest", str(root / "apply-preset.json")], check=True)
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
