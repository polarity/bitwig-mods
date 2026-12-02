"""Build and stage the independent GPL AFEC-derived audio analyzer on Windows.

No installed Sononym program is discovered or invoked. Optional model inputs are
explicit build inputs, copied into the resulting portable directory.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess

HERE = Path(__file__).resolve().parent
COMMIT = "55f17e32ef602cc324a2da84926d38e14216bbb2"
UPSTREAM = "https://github.com/emuell/AFEC"
PATCH_FILES = ["Source/CMakeLists.txt", "Build/CMakeModules/ProjectCopyExecutable.cmake",
               "Source/Crawler/XCrawler/CMakeLists.txt", "Source/Crawler/XCrawler/Source/Crawler.cpp",
               "Source/Crawler/XCrawler/Source/WinAubioFft.c", "3rdParty/Aubio/Dist/src/spectral/fft.c"]


def sha256(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def run(*args, **kwargs):
    return subprocess.run(*args, check=True, **kwargs)


def verify_public_model(source, name):
    """Reject locally replaced weights when labeling a package afec-public."""
    relative = f"Source/Crawler/XCrawler/Resources/Models/{name}"
    committed = subprocess.check_output(["git", "-C", str(source), "show", f"{COMMIT}:{relative}"])
    if committed.startswith(b"version https://git-lfs.github.com/spec"):
        expected = next(line.removeprefix("oid sha256:") for line in committed.decode().splitlines()
                        if line.startswith("oid sha256:"))
    else:
        expected = hashlib.sha256(committed).hexdigest()
    actual = sha256(source / relative)
    if actual != expected:
        raise RuntimeError(f"Public AFEC model differs from pinned upstream contents: {relative}")
    return expected


def stage(destination, *, source=None, build=None, models=None):
    if os.name != "nt":
        raise RuntimeError("The packaged analyzer currently targets Windows x64")
    explicit_models = models is not None
    source = Path(source or os.environ.get("SAMPLE_CLUSTERS_AFEC_SOURCE",
                                           HERE.parents[2] / "3rdParty-Bitwig/emuell-AFEC")).resolve()
    build = Path(build or HERE / "target/build").resolve()
    if not (source / ".git").exists():
        raise RuntimeError(f"Clone {UPSTREAM} at {COMMIT} into {source}; see native/README.md")
    head = subprocess.check_output(["git", "-C", str(source), "rev-parse", "HEAD"], text=True).strip()
    if head != COMMIT:
        raise RuntimeError(f"AFEC revision must be {COMMIT}, found {head}")
    patch = HERE / "afec.patch"
    diff = subprocess.check_output(["git", "-C", str(source), "diff", "--", *PATCH_FILES])
    if not diff:
        run(["git", "-C", str(source), "apply", str(patch)])
    for name, expected in json.loads((HERE / "source-inputs.json").read_text()).items():
        actual = hashlib.sha256((source / name).read_bytes().replace(b"\r\n", b"\n")).hexdigest()
        if actual != expected:
            raise RuntimeError(f"AFEC source input differs from the recorded patch: {name}")


    cmake = shutil.which("cmake") or "C:/Program Files/CMake/bin/cmake.exe"
    vswhere = Path(os.environ.get("ProgramFiles(x86)", "C:/Program Files (x86)")) / "Microsoft Visual Studio/Installer/vswhere.exe"
    install = subprocess.check_output([str(vswhere), "-latest", "-products", "*", "-requires",
                                       "Microsoft.VisualStudio.Component.VC.Tools.x86.x64", "-property", "installationPath"], text=True).strip()
    vcvars = Path(install) / "VC/Auxiliary/Build/vcvars64.bat"
    if not vcvars.is_file():
        raise RuntimeError("MSVC x64 tools are required")
    build.mkdir(parents=True, exist_ok=True)
    # Keep compiler setup and the one-shot build in the caller's CLI. No server.
    script = build / "build.cmd"
    script.write_text(
        f'@echo off\ncall "{vcvars}" >nul\nif errorlevel 1 exit /b %errorlevel%\n'
        f'"{cmake}" -G Ninja -S "{source / "Source"}" -B "{build}" '
        '-DCMAKE_BUILD_TYPE=Release -DBUILD_CRAWLER=ON -DBUILD_TESTS=OFF\n'
        'if errorlevel 1 exit /b %errorlevel%\n'
        f'"{cmake}" --build "{build}" --target XCrawler --parallel 4\n', encoding="utf-8")
    run([os.environ.get("COMSPEC", "cmd.exe"), "/d", "/c", str(script)])

    destination = Path(destination).resolve()
    destination.mkdir(parents=True, exist_ok=True)
    shutil.copy2(source / "Dist/Release/Crawler.exe", destination / "sample-clusters-analyzer.exe")
    model_dir = destination / "Models"
    model_dir.mkdir(exist_ok=True)
    models = Path(models).resolve() if models else source / "Source/Crawler/XCrawler/Resources/Models"
    category_name = "OneShot-Categories.model"
    if not (models / category_name).is_file():
        category_name = "OneShot-Classification.model"
    for input_name, output_name in [("OneShot-vs-Loops.model", "OneShot-vs-Loops.model"),
                                    (category_name, "OneShot-Categories.model")]:
        data = models / input_name
        if data.read_bytes().startswith(b"version https://git-lfs.github.com/spec"):
            raise RuntimeError(f"Unfetched Git LFS model: {data}")
        if not explicit_models:
            verify_public_model(source, input_name)
        shutil.copy2(data, model_dir / output_name)
    if not explicit_models and {p.name for p in model_dir.glob("*.model")} != {
        "OneShot-vs-Loops.model", "OneShot-Categories.model"
    }:
        raise RuntimeError("Unexpected model files in the public analyzer staging directory")

    # LightGBM's only non-system DLL dependency is the redistributable OpenMP runtime.
    runtimes = sorted((Path(install) / "VC/Redist/MSVC").glob("*/x64/Microsoft.VC*.OpenMP/vcomp140.dll"))
    if not runtimes:
        raise RuntimeError("MSVC x64 redistributable OpenMP runtime was not found")
    shutil.copy2(runtimes[-1], destination / "vcomp140.dll")
    licenses = destination / "licenses"
    licenses.mkdir(exist_ok=True)
    shutil.copy2(HERE / "COPYING", licenses / "AFEC-GPL-3.0.txt")
    for library in ["Aubio", "Boost", "Flac", "Iconv", "LibXtract", "LightGBM", "Msgpack",
                    "Ogg", "Vorbis", "Resample", "Shark", "Sqlite", "ZLib", "Ctpl"]:
        base = source / "3rdParty" / library / "Dist"
        if base.is_dir():
            for file in base.iterdir():
                if file.is_file() and file.name.lower().startswith(("license", "copying", "copyright", "notice")):
                    shutil.copy2(file, licenses / f"{library}-{file.name}")
    (licenses / "MSVC-OpenMP.txt").write_text(
        "Microsoft Visual C++ OpenMP runtime, redistributed from the licensed MSVC Build Tools redist directory.\n"
        "https://visualstudio.microsoft.com/license-terms/\n", encoding="utf-8")
    shutil.copy2(patch, destination / "afec.patch")
    # Include the upstream source snapshot and our exact patch beside the local binary.
    run(["git", "-C", str(source), "archive", "--format=tar.gz", "-o",
         str(destination / "afec-source.tar.gz"), COMMIT], env={**os.environ, "GIT_LFS_SKIP_SMUDGE": "1"})
    provenance = {
        "engine": "Sample Clusters Analyzer", "upstream": UPSTREAM, "commit": COMMIT,
        "license": "GPL-3.0-or-later", "patch_sha256": sha256(patch),
        "models": "explicit-local-model-input" if explicit_models else "afec-public",
        "files": {p.relative_to(destination).as_posix(): sha256(p) for p in
                  [destination / "sample-clusters-analyzer.exe", *sorted(model_dir.glob("*.model"))]},
    }
    (destination / "provenance.json").write_text(json.dumps(provenance, indent=2) + "\n", encoding="utf-8")
    (destination / "README.md").write_text(
        (HERE / "README.md").read_text(encoding="utf-8").replace("../docs/", "../../docs/"), encoding="utf-8")
    return destination


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", type=Path)
    parser.add_argument("--build", type=Path)
    parser.add_argument("--models", type=Path, help="Explicit local model input; never auto-discovered")
    parser.add_argument("--out", type=Path, default=HERE / "target/analyzer")
    args = parser.parse_args()
    stage(args.out, source=args.source, build=args.build, models=args.models)
