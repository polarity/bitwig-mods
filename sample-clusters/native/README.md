# Standalone audio analyzer

Native targets include Windows x64 and macOS on Apple Silicon. Derived from the public Sononym 1.0
ancestor, AFEC, with corrected FFT normalization. It is not a byte-identical
reconstruction of Sononym 1.6.15. See
`../docs/sononym-engine.md` for measured differences.

The mod runs the bundled analyzer with adjacent models. Windows uses
`sample-clusters-analyzer.exe` and MSVC OpenMP. macOS uses the extensionless
`sample-clusters-analyzer` with system frameworks. It does not discover or execute an installed
Sononym application. There are no filename-derived classification features.

## Apple Silicon build

Run these commands from the repository root with native Rust, Apple Command
Line Tools, Python 3.9+, CMake and Ninja. Use the original public dev.47 ZIP.
The build checks its SHA-256, extracts the pinned source, patch and models,
and downloads the Mac libraries from AFEC at the same commit. It verifies
each library against its Git LFS pointer before linking. Allow several GB
of scratch space. The output directory must be new.

```sh
python3 sample-clusters/native/build_macos.py /path/to/sample-clusters-0.1.0-dev.47.zip dist/mac-indexer
SAMPLE_CLUSTERS_TEST_ANALYZER="$PWD/dist/mac-indexer/analyzer/sample-clusters-analyzer" \
  cargo test --locked --manifest-path sample-clusters/indexer/Cargo.toml -- --include-ignored
```

Pass the complete output directory to the Windows reference builder with
`--mod sample-clusters --sample-clusters-macos /path/to/mac-indexer`.
It combines both native targets with one set of public models and source.
The macOS build explicitly includes the portable FFT wrapper, which AFEC's
source glob would otherwise skip because its filename starts with Win.
The Patchbay importer drops execute permissions. The mod restores owner
execute permission for both programs on first use.

## Windows source and build

Upstream: https://github.com/emuell/AFEC

Revision: `55f17e32ef602cc324a2da84926d38e14216bbb2`, GPL-3.0-or-later.
The separate analyzer retains its GPL license; it is not relicensed as MIT.
The package contains the upstream source snapshot, `afec.patch`, dependency
notices and a `provenance.json` with executable/model hashes.

Clone that revision into `F:/GitHub/3rdParty-Bitwig/emuell-AFEC`. Fetch its
Windows x64 libraries and public models through Git LFS:

```powershell
git lfs pull --include="3rdParty/*/Library/Win/x64/*,Source/Crawler/XCrawler/Resources/Models/*" --exclude=""
python sample-clusters/native/build_analyzer.py
```

Run the first command inside the AFEC checkout. The build script requires
CMake, Ninja (available in MSVC's developer environment), MSVC x64 Build Tools
and a Windows 10 SDK. It verifies the pinned revision and applies only the
recorded patch. The patch updates Windows SDK/Unicode build settings, removes
shell-sensitive post-build echo commands, identifies this build as Sample
Clusters Analyzer, and adds a UTF-8 `--paths-file` input. A compiled Aubio FFT
wrapper scales the portable Ooura backend to match the IPP branch: forward
transform gain 1/2, inverse transform gain 1/N. Without that adjustment, YIN-fast
pitch/confidence and the derived classifier inputs differ substantially.
The original GPL Aubio source and copyright are retained in the source snapshot.
No Intel runtime is needed. The patch does not train models or alter category
thresholds to fit reference labels.

`--source`, `--build`, and `--out` override build paths. `--models` explicitly
selects model inputs for local experiments. Such inputs are copied once;
the resulting directory needs no original application or model directory.
The standard release build uses AFEC's public models.
The default build checks each public model against the pinned upstream Git
contents (or its recorded Git LFS SHA-256). Locally replaced weights fail this
check instead of being mislabeled public. Dev.42 tester packages use this default.

An explicit private
model input is recorded separately in provenance and does not become public
AFEC model data. Private experiment packages are not public release artifacts.

## Runtime

The indexer resolves `analyzer/sample-clusters-analyzer.exe` beside itself.
Models reside in `analyzer/Models`. `SAMPLE_CLUSTERS_ANALYZER` can explicitly
select another build of this standalone analyzer; `none` disables fresh
classification for portable tests. There is no Sononym installation fallback.

For source reconstruction, extract `afec-source.tar.gz`, initialize a checkout
or fetch the pinned upstream revision, and apply `afec.patch`. Library source
is in `3rdParty`; upstream prebuilt static libraries use Git LFS. Build with
the settings above. The source archive stores Git LFS pointers for prebuilt
libraries, not their binary contents.
