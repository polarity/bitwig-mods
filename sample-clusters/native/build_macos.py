"""Build the Apple Silicon indexer and AFEC from the pinned dev.47 source distribution."""
import argparse
from concurrent.futures import ThreadPoolExecutor
import hashlib
import json
from pathlib import Path
import platform
import shutil
import subprocess
import sys
import tempfile
from zipfile import ZipFile

HERE = Path(__file__).resolve().parent
RELEASE_SHA256 = "ea83ec05901ac2fdeaea2da6418e61bc8f3dd78d23f5eb8075428053684d1800"
TARGET = "aarch64-apple-darwin"


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def fetch_library(src, path, commit):
    # git archive records LFS pointers. Verify the pinned object before linking it.
    expected = path.read_text().split("oid sha256:")[1].split()[0]
    url = f"https://media.githubusercontent.com/media/emuell/AFEC/{commit}/{path.relative_to(src)}"
    subprocess.run(["curl", "-fsSL", "--retry", "2", url, "-o", path], check=True)
    if digest(path) != expected:
        raise ValueError(f"Incorrect AFEC library digest for {path.name}")


def stage(release, out, work):
    if digest(release) != RELEASE_SHA256:
        raise ValueError("Expected the unmodified public Sample Clusters dev.47 ZIP")
    src = work / "afec"
    src.mkdir()
    analyzer = out / "analyzer"
    analyzer.mkdir(parents=True)
    prefix = "sample-clusters/indexer/analyzer/"
    with ZipFile(release) as package:
        for name in package.namelist():
            if name.startswith(prefix) and not name.endswith(("/", ".exe", ".dll", "MSVC-OpenMP.txt")):
                dest = analyzer / name[len(prefix):]
                dest.parent.mkdir(parents=True, exist_ok=True)
                with package.open(name) as stream, dest.open("wb") as file:
                    shutil.copyfileobj(stream, file)
    provenance = json.loads((analyzer / "provenance.json").read_text())
    subprocess.run(["tar", "xzf", analyzer / "afec-source.tar.gz", "-C", src], check=True)
    # The scratch folder can be inside bitwig-mods. Keep git apply rooted at AFEC.
    subprocess.run(["git", "init", "-q"], cwd=src, check=True)
    subprocess.run(["git", "apply", analyzer / "afec.patch"], cwd=src, check=True)
    for name, expected in json.loads((HERE / "source-inputs.json").read_text()).items():
        if hashlib.sha256((src / name).read_bytes().replace(b"\r\n", b"\n")).hexdigest() != expected:
            raise ValueError(f"Unexpected patched source: {name}")
    libs = list(src.glob("3rdParty/*/Library/Mac/*.a"))
    with ThreadPoolExecutor(4) as pool:
        list(pool.map(lambda p: fetch_library(src, p, provenance["commit"]), libs))
    # AFEC normally excludes Win*.c on Darwin. The patched FFT wrapper is portable.
    with (src / "Source/Crawler/XCrawler/CMakeLists.txt").open("a") as cmake:
        cmake.write("""
target_include_directories(XCrawler PRIVATE ${CMAKE_SOURCE_DIR}/../3rdParty/Aubio/Mac ${CMAKE_SOURCE_DIR}/../3rdParty/Aubio/Dist/src)
target_sources(XCrawler PRIVATE Source/WinAubioFft.c)
""")
    build = work / "build"
    subprocess.run(["cmake", "-S", src / "Source", "-B", build, "-G", "Ninja",
                    "-DCMAKE_BUILD_TYPE=Release", "-DCMAKE_POLICY_VERSION_MINIMUM=3.5"], check=True)
    subprocess.run(["cmake", "--build", build, "--target", "XCrawler", "-j", "6"], check=True)
    binary = analyzer / "sample-clusters-analyzer"
    shutil.copy2(src / "Dist/Release/Crawler", binary)
    provenance["files"].pop(binary.name + ".exe")
    provenance["files"][binary.name] = digest(binary)
    provenance["target"] = TARGET
    (analyzer / "provenance.json").write_text(json.dumps(provenance, indent=2) + "\n")
    for name in ("README.md", "build_macos.py"):
        shutil.copy2(HERE / name, analyzer)
    manifest = HERE.parent / "indexer/Cargo.toml"
    subprocess.run(["cargo", "build", "--locked", "--release", "--manifest-path", manifest,
                    "--target-dir", work / "rust"], check=True)
    shutil.copy2(work / "rust/release/sample-clusters-indexer", out)
    sys.path.insert(0, str(HERE.parents[1] / "tools"))
    from build_releases import indexer_notices
    indexer_notices(manifest, TARGET, out)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("release", type=Path)
    parser.add_argument("out", type=Path)
    args = parser.parse_args()
    if sys.platform != "darwin" or platform.machine() != "arm64":
        parser.error("Use an Apple Silicon Mac with native Rust and Apple Clang")
    args.out.parent.mkdir(parents=True, exist_ok=True)
    if args.out.exists():
        parser.error("Use a new output directory")
    with tempfile.TemporaryDirectory(dir=args.out.parent.resolve()) as folder:
        workspace = Path(folder)
        stage(args.release, workspace / "indexer", workspace)
        (workspace / "indexer").rename(args.out)
