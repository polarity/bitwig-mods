"""Build release ZIPs using Patchbay's SDK and a stock Bitwig install."""

import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
from zipfile import ZipFile

from check_package import check_packages, package_identity


PIANO_ROLL_MODS = ("scale-fold", "step-sequencer")
# Generic widget child removal can detach the native Drum/Hybrid button before
# its single-child wrapper finishes updating (Step Sequencer 0.1.0-dev.5).
WIDGET_CHILD_REMOVERS = {
    "6.1.3": ("Xzi", "(Ldvm;)V"),
    "6.1.7": ("neH", "(LdwF;)V"),
}


def deliver_package(staged, destination):
    """Create the published file in its final directory so it inherits that directory's ACL."""
    # On Windows, renaming from TemporaryDirectory preserves its private ACL.
    # Copy only the bytes into a sibling file, then rename the completed copy.
    copy = tempfile.NamedTemporaryFile(dir=destination.parent, prefix=".package-", delete=False)
    temporary = Path(copy.name)
    try:
        with copy, staged.open("rb") as source:
            shutil.copyfileobj(source, copy)
        temporary.rename(destination)
    finally:
        temporary.unlink(missing_ok=True)


def stage_sample_clusters(source, workspace, *, models=None, macos=None):
    """Build the Windows indexer and stage it with the Java mod and dependency notices."""
    manifest = source / "indexer/Cargo.toml"
    target = "x86_64-pc-windows-msvc"
    target_dir = source / "indexer/target"
    cargo = ["cargo", "--color", "never"]
    subprocess.run([*cargo, "build", "--release", "--locked", "--manifest-path", str(manifest),
                    "--target", target, "--target-dir", str(target_dir)], check=True)
    staged = workspace / "sample-clusters"
    staged.mkdir()
    for name in ("README.md", "build.json", "mod.json"):
        shutil.copy2(source / name, staged / name)
    for name in ("src", "package"):
        shutil.copytree(source / name, staged / name)
    if (source / "docs").is_dir():
        shutil.copytree(source / "docs", staged / "package/docs")
    shutil.copytree(source / "native", staged / "package/native",
                    ignore=shutil.ignore_patterns("target", "__pycache__"))
    indexer = staged / "package/indexer"
    indexer.mkdir()
    shutil.copy2(target_dir / target / "release/sample-clusters-indexer.exe", indexer)
    import importlib.util
    spec = importlib.util.spec_from_file_location("sample_clusters_analyzer", source / "native/build_analyzer.py")
    analyzer_builder = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(analyzer_builder)
    analyzer = analyzer_builder.stage(source / "native/target/analyzer",
                                     build=os.environ.get("SAMPLE_CLUSTERS_AFEC_BUILD"), models=models)
    shutil.copytree(analyzer, indexer / "analyzer")

    if macos:
        add_macos_indexer(indexer, macos)
    indexer_notices(manifest, target, indexer)
    return staged


def add_macos_indexer(indexer, macos):
    """Share the exact same public AFEC source and models between both binaries."""
    analyzer = indexer / "analyzer"
    native = macos / "analyzer"
    metadata = json.loads((native / "provenance.json").read_text(encoding="utf-8"))
    if metadata["target"] != "aarch64-apple-darwin" or metadata["models"] != "afec-public":
        raise ValueError("Expected the public Apple Silicon analyzer")
    for name in ("Models/OneShot-vs-Loops.model", "Models/OneShot-Categories.model"):
        if hashlib.sha256((analyzer / name).read_bytes()).hexdigest() != metadata["files"][name]:
            raise ValueError(f"Different AFEC model: {name}")
    for name in ("afec-source.tar.gz", "afec.patch"):
        if (native / name).read_bytes() != (analyzer / name).read_bytes():
            raise ValueError(f"Different AFEC source: {name}")
    binary = native / "sample-clusters-analyzer"
    if hashlib.sha256(binary.read_bytes()).hexdigest() != metadata["files"][binary.name]:
        raise ValueError("Incorrect macOS analyzer digest")
    shutil.copy2(macos / "sample-clusters-indexer", indexer)
    shutil.copytree(macos / "licenses", indexer / "licenses-macos")
    shutil.copy2(binary, analyzer)
    shutil.copy2(native / "provenance.json", analyzer / "provenance-macos.json")
    shutil.copy2(native / "build_macos.py", analyzer)


def indexer_notices(manifest, target, indexer):
    """Collect licenses for the dependencies built for this specific Rust target."""
    metadata = json.loads(subprocess.check_output(
        ["cargo", "--color", "never", "metadata", "--locked", "--format-version", "1", "--manifest-path", str(manifest),
         "--filter-platform", target], encoding="utf-8"
    ))
    graph = metadata["resolve"]
    dependencies = {node["id"]: node["deps"] for node in graph["nodes"]}
    visited = {graph["root"]}
    pending = [graph["root"]]
    while pending:
        for dependency in dependencies[pending.pop()]:
            package_id = dependency["pkg"]
            if package_id not in visited and any(edge["kind"] is None for edge in dependency["dep_kinds"]):
                visited.add(package_id)
                pending.append(package_id)
    notices = indexer / "licenses"
    notices.mkdir()
    lines = ["Rust indexer dependencies. License and notice files are grouped by crate.", ""]
    for package in sorted(metadata["packages"], key=lambda item: (item["name"], item["version"])):
        if package["id"] not in visited or package["id"] == graph["root"]:
            continue
        name, version = package["name"], package["version"]
        lines.append(f"{name} {version} | {package['license']} | https://crates.io/crates/{name}/{version}")
        source_dir = Path(package["manifest_path"]).parent
        texts = [file for file in source_dir.iterdir()
                 if file.is_file() and file.name.upper().startswith(("LICENSE", "COPYING", "NOTICE"))]
        if package["license_file"]:
            texts.append(source_dir / package["license_file"])
        if texts:
            dest = notices / f"{name}-{version}"
            dest.mkdir()
            for file in set(texts):
                shutil.copy2(file, dest / file.name)
    lines.extend(["", "Bundled SQLite is in the public domain.",
                  "https://sqlite.org/copyright.html"])
    (notices / "THIRD-PARTY-NOTICES.txt").write_text("\n".join(lines) + "\n", encoding="utf-8")


def preflight(mod, bitwig_version, package, *, jdk_bin=None, bitwig_bin=None, modkit_jar=None, compile_jar=None, patchbay_release=None):
    if mod == "recipe-lab":
        from test_recipe_lab import run_tests
        run_tests(jdk_bin, bitwig_bin, package)
        print("PREFLIGHT_OK recipe-lab: packaged JSON contract and musical-range planning", flush=True)
    if mod == "multi-bus-eq":
        from test_multi_bus_eq import run_tests
        run_tests(jdk_bin, bitwig_bin, package)
        print("PREFLIGHT_OK multi-bus-eq: project identity, storage hooks, dialog layout and device selection", flush=True)
        return
    if mod == "lock-states":
        if jdk_bin is None or bitwig_bin is None or modkit_jar is None or patchbay_release is None:
            raise SystemExit("PREFLIGHT_FAILED lock-states: JDK, Bitwig libraries, mod kit and released Patchbay loader are required")
        command = [sys.executable, str(Path(__file__).with_name("test_lock_states.py")),
                   "--jdk-bin", str(jdk_bin), "--bitwig-bin", str(bitwig_bin),
                   "--package", str(package), "--modkit-jar", str(modkit_jar),
                   "--patchbay-release", str(patchbay_release)]
        if compile_jar is not None:
            command += ["--compile-jar", str(compile_jar)]
        try:
            subprocess.run(command, check=True)
        except subprocess.CalledProcessError:
            raise SystemExit("PREFLIGHT_FAILED lock-states: packaged state/range/storage regressions failed; ZIP was not released") from None
        print("PREFLIGHT_OK lock-states: packaged capture, recall, note sequences, native ranges and document persistence", flush=True)
        return
    if mod not in PIANO_ROLL_MODS:
        return

    remover = WIDGET_CHILD_REMOVERS.get(bitwig_version)
    if remover is None:
        raise SystemExit(f"PREFLIGHT_FAILED {mod}: identify the widget child remover for Bitwig {bitwig_version}")

    # Patchbay derives uses.tsv from the compiled helper, including method handles.
    with ZipFile(package) as archive:
        try:
            uses = archive.read(f"{mod}/uses.tsv").decode("utf-8")
        except KeyError:
            raise SystemExit(f"PREFLIGHT_FAILED {mod}: package is missing uses.tsv") from None

    for row in uses.splitlines():
        parts = row.split("\t")
        if parts[0] == "M" and tuple(parts[2:4]) == remover:
            _, owner, name, descriptor, _ = parts
            raise SystemExit(
                f"PREFLIGHT_FAILED {mod}: {owner}.{name}{descriptor} can leave the Drum/Hybrid "
                "button detached. Keep the native child in its wrapper and add the custom button "
                "while building the mode strip."
            )
    print(f"PREFLIGHT_OK {mod}: no generic widget child removal")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for option in ("patchbay-source", "patchbay-release", "bitwig-bin", "jdk-bin"):
        parser.add_argument("--" + option, required=True, type=Path)
    parser.add_argument("--out", type=Path, default=Path("dist"))
    native_options = parser.add_mutually_exclusive_group()
    native_options.add_argument("--sample-clusters-macos", type=Path,
                                help="Also bundle the Apple Silicon directory produced by native/build_macos.py")
    native_options.add_argument("--sample-clusters-models", type=Path,
                        help="Explicit local model inputs for a private Sample Clusters experiment; default: public AFEC models")
    parser.add_argument("--verification-runtime", type=Path,
                        help="A Bitwig jre folder for offline preparation when --bitwig-bin has no jre next to it")
    parser.add_argument("--dependency-package", type=Path, action="append", default=[],
                        help="Use a released dependency ZIP outside the bundled frameworks")
    parser.add_argument(
        "--mod", choices=(*PIANO_ROLL_MODS, "repitch-transpose", "popup-live-preview", "note-intervals", "chord-tools",
                          "shape-amounts", "external-audio-editor", "lock-states", "scalpel-stems",
                          "agent-bridge", "production-logger", "multi-bus-eq", "dettato-audio-to-midi",
                          "sample-clusters", "recipe-lab")
    )
    args = parser.parse_args()
    repo = Path(__file__).resolve().parent.parent
    source, release, bitwig, jdk, out = (
        p.resolve() for p in (
            args.patchbay_source, args.patchbay_release, args.bitwig_bin,
            args.jdk_bin, args.out,
        )
    )
    mods = (args.mod,) if args.mod else PIANO_ROLL_MODS
    external = {}
    for path in args.dependency_package:
        mod_id, version = package_identity(path)
        if mod_id in external:
            parser.error(f"multiple --dependency-package ZIPs supply {mod_id}")
        external[mod_id] = (version, path.resolve())
    reference_build = None
    framework_jars = {}
    packages = {}
    for mod in mods:
        manifest = json.loads((repo / mod / "mod.json").read_text(encoding="utf-8"))
        version = manifest["built_against"]["bitwig_version"]
        if reference_build and version != reference_build:
            parser.error("select --mod when the mods target different Bitwig versions")
        reference_build = version
        package = out / f"{mod}-{manifest['mod']['version']}.zip"
        if package.exists():
            parser.error(f"{package} exists; choose a fresh --out to rebuild it")
        packages[mod] = package
        build = json.loads((repo / mod / "build.json").read_text(encoding="utf-8"))
        for dependency in build.get("classpath_mods", []):
            framework_id, expected_version = dependency.split("@", 1)
            if framework_id in external:
                version, zip_path = external[framework_id]
                if version != expected_version:
                    parser.error(f"{mod} expects {dependency}; {zip_path.name} contains {framework_id}@{version}")
                continue
            framework = release / "mods" / framework_id
            if not (framework / "mod.json").is_file():
                parser.error(f"{mod} expects {dependency}; supply its release with --dependency-package")
            actual_version = json.loads((framework / "mod.json").read_text(encoding="utf-8"))["mod"]["version"]
            if actual_version != expected_version:
                parser.error(f"{mod} expects {dependency}; the Patchbay bundle has {framework_id}@{actual_version}")
            framework_jars[f"{framework_id}-{actual_version}.zip"] = framework / "helper.jar"

    kit = {name: release / "modkit" / name for name in ("bml-api.jar", "bml-modkit.jar")}
    map_info = json.loads((release / f"maps/windows-{reference_build}-map1/map.json").read_text(encoding="utf-8"))
    if hashlib.sha256((bitwig / "bitwig.jar").read_bytes()).hexdigest() != map_info["target_jar_sha256"]:
        parser.error(f"--bitwig-bin must point to stock Bitwig Studio {reference_build} on Windows")

    with tempfile.TemporaryDirectory(prefix="polarity-mods-") as tmp:
        workspace = Path(tmp)
        staged_sample_clusters = stage_sample_clusters(repo / "sample-clusters", workspace,
                                                      models=args.sample_clusters_models, macos=args.sample_clusters_macos) if "sample-clusters" in mods else None
        (workspace / "workspace.json").write_text(
            json.dumps({"mods": str(repo), "bitwig_jars": {reference_build: str(bitwig)}}), encoding="utf-8"
        )
        os.environ["BML_WORKSPACE"] = str(workspace)
        sys.path.insert(0, str(source / "tools"))
        import build_mod

        # Patchbay's builder pins the JDK to a local install and expects framework release ZIPs.
        # Use the same compiler version and read the framework JARs from the tester bundle.
        build_mod.JDK = jdk
        build_mod.modkit.JDK = jdk
        build_mod.modkit.CACHE = workspace / "compile-cache"
        build_mod.modkit.ensure = lambda: kit
        release_member = build_mod.release_member
        mod_dir = build_mod.ws.mod_dir

        def source_dir(mod_id):
            if mod_id in external:
                return workspace / "external" / mod_id
            if mod_id == "sample-clusters" and staged_sample_clusters is not None:
                return staged_sample_clusters
            return mod_dir(mod_id)

        def read_release_member(path, name):
            mod_id = path.parent.parent.name
            if mod_id in external and path.parent.parent.parent == workspace / "external":
                return release_member(external[mod_id][1], name)
            if path.name in framework_jars and name == "helper.jar":
                return framework_jars[path.name].read_bytes()
            return release_member(path, name)

        build_mod.ws.mod_dir = source_dir
        build_mod.release_member = read_release_member
        out.mkdir(parents=True, exist_ok=True)
        with tempfile.TemporaryDirectory(prefix=".build-", dir=out) as staging_dir:
            staging = Path(staging_dir)
            for mod, package in packages.items():
                sys.argv = ["build_mod.py", mod, "--out", str(staging)]
                result = build_mod.main()
                if result:
                    return result
                compile_jar = workspace / "compile-cache" / reference_build / f"bitwig{reference_build.replace('.', '')}-compile.jar"
                preflight(mod, reference_build, staging / package.name, jdk_bin=jdk, bitwig_bin=bitwig,
                            modkit_jar=kit["bml-modkit.jar"], compile_jar=compile_jar, patchbay_release=release)

            # Lock States' own preflight already imports and prepares its ZIP.
            unchecked = [staging / package.name for mod, package in packages.items() if mod != "lock-states"]
            if unchecked:
                try:
                    prepared = check_packages(unchecked, patchbay_release=release, jdk_bin=jdk, bitwig_bin=bitwig,
                                              map_directory=release / f"maps/windows-{reference_build}-map1", out=workspace / "package-check",
                                              verification_runtime=args.verification_runtime,
                                              dependency_packages=[path for _, path in external.values()])
                    if "shape-amounts" in packages:
                        from test_shape_amounts import run_tests
                        run_tests(jdk, bitwig, kit["bml-modkit.jar"], compile_jar, prepared)
                except subprocess.CalledProcessError:
                    raise SystemExit("PREFLIGHT_FAILED package checks, see the output above; no ZIP was released") from None
                except AssertionError as failure:
                    raise SystemExit(f"PREFLIGHT_FAILED map or Bitwig JAR checksum: {failure}; no ZIP was released") from None
                print("PREFLIGHT_OK import, checksums, availability and offline preparation: "
                      + ", ".join(mod for mod in packages if mod != "lock-states"), flush=True)

            for package in packages.values():
                deliver_package(staging / package.name, package)
                print(f"READY {package}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
