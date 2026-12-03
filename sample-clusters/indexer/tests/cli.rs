use rusqlite::Connection;
use std::fs;
use std::io::Write;
use std::path::Path;
use std::process::{Command, Output, Stdio};

const KICK: &[u8] = include_bytes!("../../package/demo/Kick 1.wav");
const PAD: &[u8] = include_bytes!("../../package/demo/Pad 1.wav");

fn extended_wave(canonical: &[u8], extra: usize) -> Vec<u8> {
    let mut wave = canonical[..36].to_vec();
    wave.extend(vec![0; extra]);
    wave.extend(&canonical[36..]);
    let length = wave.len();
    wave[4..8].copy_from_slice(&((length - 8) as u32).to_le_bytes());
    wave[16..20].copy_from_slice(&(16 + extra as u32).to_le_bytes());
    wave
}

#[test]
fn extended_pcm_and_float_headers_preserve_audio_and_retry_cached_failures() {
    let dir = tempfile::tempdir().unwrap();
    let root = dir.path().join("Samples");
    fs::create_dir(&root).unwrap();
    let mut float = KICK[..44].to_vec();
    float.truncate(44);
    float[20..22].copy_from_slice(&3u16.to_le_bytes());
    float[28..32].copy_from_slice(&128_000u32.to_le_bytes());
    float[32..34].copy_from_slice(&4u16.to_le_bytes());
    float[34..36].copy_from_slice(&32u16.to_le_bytes());
    for frame in KICK[44..].as_chunks::<2>().0 {
        float.extend((f32::from(i16::from_le_bytes(*frame)) / 32768.).to_le_bytes());
    }
    let length = float.len();
    float[4..8].copy_from_slice(&((length - 8) as u32).to_le_bytes());
    float[40..44].copy_from_slice(&((length - 44) as u32).to_le_bytes());
    for (name, canonical, extra) in [("pcm", KICK, 4), ("float", float.as_slice(), 44)] {
        fs::write(root.join(format!("{name}.wav")), canonical).unwrap();
        fs::write(
            root.join(format!("{name}-extended.wav")),
            extended_wave(canonical, extra),
        )
        .unwrap();
    }
    let db = dir.path().join("index.sqlite");
    let result = output(&db, "configure", "map", &[&root]);
    assert!(result.contains("INDEX\t4\t0\t0"), "{result}");
    let conn = Connection::open(&db).unwrap();
    for name in ["pcm", "float"] {
        let properties = |suffix: &str| -> (i64, u32, Vec<u8>) {
            conn.query_row(
                "SELECT frames,sample_rate,sound FROM files WHERE path=?1",
                [root.join(format!("{name}{suffix}.wav")).to_str().unwrap()],
                |row| Ok((row.get(0)?, row.get(1)?, row.get(2)?)),
            )
            .unwrap()
        };
        assert_eq!(properties(""), properties("-extended"));
    }
    let padded = root.join("pcm-extended.wav");
    assert_eq!(fs::read(&padded).unwrap(), extended_wave(KICK, 4));
    conn.execute(
        "UPDATE files SET sound=NULL, error='malformed stream: wav: malformed fmt_pcm chunk'
                  WHERE path=?1",
        [padded.to_str().unwrap()],
    )
    .unwrap();
    let retried = output(&db, "scan", "map", &[]);
    assert!(retried.contains("SCAN\t1\t3\t0"), "{retried}");
    let cached = output(&db, "scan", "map", &[]);
    assert!(cached.contains("SCAN\t0\t4\t0"), "{cached}");
}

#[test]
fn extended_wave_fallback_rejects_truncation_and_inconsistent_format() {
    let dir = tempfile::tempdir().unwrap();
    let root = dir.path().join("Samples");
    fs::create_dir(&root).unwrap();
    let mut truncated = extended_wave(KICK, 4);
    truncated.truncate(truncated.len() - 100);
    fs::write(root.join("truncated.wav"), truncated).unwrap();
    let mut invalid = extended_wave(KICK, 4);
    invalid[32..34].copy_from_slice(&9u16.to_le_bytes());
    fs::write(root.join("invalid.wav"), invalid).unwrap();
    let result = output(
        &dir.path().join("index.sqlite"),
        "configure",
        "map",
        &[&root],
    );
    assert!(result.contains("INDEX\t0\t2\t0"), "{result}");
}

#[test]
fn decodes_aiff_through_its_last_packet() {
    let dir = tempfile::tempdir().unwrap();
    let root = dir.path().join("AIFF");
    fs::create_dir(&root).unwrap();
    let pcm = &KICK[44..];
    let mut aiff = Vec::new();
    aiff.extend(b"FORM");
    aiff.extend((pcm.len() as u32 + 46).to_be_bytes());
    aiff.extend(b"AIFFCOMM");
    aiff.extend(18u32.to_be_bytes());
    aiff.extend(1u16.to_be_bytes());
    aiff.extend((pcm.len() as u32 / 2).to_be_bytes());
    aiff.extend(16u16.to_be_bytes());
    // AIFF uses an 80-bit floating-point sample rate.
    aiff.extend([0x40, 0x0d, 0xfa, 0, 0, 0, 0, 0, 0, 0]);
    aiff.extend(b"SSND");
    aiff.extend((pcm.len() as u32 + 8).to_be_bytes());
    aiff.extend([0; 8]);
    for frame in pcm.as_chunks::<2>().0 {
        aiff.extend([frame[1], frame[0]]);
    }
    fs::write(root.join("Kick.aiff"), aiff).unwrap();

    let db = dir.path().join("index.sqlite");
    let first = output(&db, "configure", "0", &[&root]);
    assert!(first.contains("INDEX\t1\t0\t0\t0\t0"), "{first}");
    let conn = Connection::open(&db).unwrap();
    let audio: (i64, u32, u32) = conn
        .query_row(
            "SELECT frames, sample_rate, channels FROM files",
            [],
            |row| Ok((row.get(0)?, row.get(1)?, row.get(2)?)),
        )
        .unwrap();
    assert_eq!(audio, (12_800, 32_000, 1));
}

fn run(db: &Path, command: &str, page: &str, folders: &[&Path]) -> Output {
    let lines = folders
        .iter()
        .map(|folder| hex::encode(folder.to_str().unwrap()));
    run_with_input(db, command, page, lines)
}

fn run_with_input(
    db: &Path,
    command: &str,
    page: &str,
    lines: impl IntoIterator<Item = String>,
) -> Output {
    run_with_engine(db, command, page, lines, "none")
}

fn run_with_engine(
    db: &Path,
    command: &str,
    page: &str,
    lines: impl IntoIterator<Item = String>,
    engine: &str,
) -> Output {
    let mut child = Command::new(env!("CARGO_BIN_EXE_sample-clusters-indexer"))
        .env("SAMPLE_CLUSTERS_ANALYZER", engine)
        .args([db.as_os_str(), command.as_ref(), page.as_ref()])
        .stdin(Stdio::piped())
        .stdout(Stdio::piped())
        .stderr(Stdio::piped())
        .spawn()
        .unwrap();
    let mut input = child.stdin.take().unwrap();
    for line in lines {
        writeln!(input, "{line}").unwrap();
    }
    drop(input);
    child.wait_with_output().unwrap()
}

#[test]
#[ignore = "requires the independently built analyzer; set SAMPLE_CLUSTERS_TEST_ANALYZER"]
fn native_engine_ignores_names_and_reuses_versioned_cache() {
    let analyzer = std::env::var("SAMPLE_CLUSTERS_TEST_ANALYZER")
        .expect("Set SAMPLE_CLUSTERS_TEST_ANALYZER to the standalone analyzer");
    let crawler = analyzer.as_str();
    assert!(Path::new(crawler).is_file());
    let dir = tempfile::tempdir().unwrap();
    let root = dir.path().join("D Phrygian Päds 循 Loops");
    fs::create_dir(&root).unwrap();
    fs::write(root.join("Snare F#3 Minor.wav"), KICK).unwrap();
    fs::write(root.join("Bass One Shot C1.wav"), KICK).unwrap();
    let db = dir.path().join("native.sqlite");
    let first = run_with_engine(
        &db,
        "configure",
        "map",
        [hex::encode(root.to_str().unwrap())],
        crawler,
    );
    assert!(
        first.status.success(),
        "{}",
        String::from_utf8_lossy(&first.stderr)
    );
    let conn = Connection::open(&db).unwrap();
    let rows: Vec<(String, u8, u8, Vec<u8>)> = conn
        .prepare("SELECT category,form,note,features FROM audio_analysis ORDER BY path")
        .unwrap()
        .query_map([], |r| Ok((r.get(0)?, r.get(1)?, r.get(2)?, r.get(3)?)))
        .unwrap()
        .collect::<rusqlite::Result<_>>()
        .unwrap();
    assert_eq!(rows.len(), 2);
    assert_eq!(
        rows[0], rows[1],
        "identical audio must ignore conflicting path labels"
    );
    assert_eq!(rows[0].0, "KICK");
    let cached = run_with_engine(&db, "scan", "map", Vec::new(), crawler);
    assert!(cached.status.success());
    assert!(!String::from_utf8_lossy(&cached.stdout).contains("PROGRESS\tNATIVE"));
    conn.execute("UPDATE audio_analysis SET engine_key='old-model'", [])
        .unwrap();
    let changed_model = run_with_engine(&db, "analyze", "map", Vec::new(), crawler);
    assert!(changed_model.status.success());
    assert!(String::from_utf8_lossy(&changed_model.stdout).contains("PROGRESS\tNATIVE"));

    // Independent reference for the FFT normalization: this confidence changed
    // substantially with the old portable backend, regardless of model weights.
    let cymbal = root.join("Kick One Shot C1.wav");
    fs::write(&cymbal, include_bytes!("../../package/demo/Cymbal 1.wav")).unwrap();
    let golden = run_with_engine(&db, "scan", "map", Vec::new(), crawler);
    assert!(
        golden.status.success(),
        "{}",
        String::from_utf8_lossy(&golden.stderr)
    );
    let payload: String = conn
        .query_row(
            "SELECT payload FROM audio_analysis WHERE path=?1",
            [cymbal.to_str().unwrap()],
            |r| r.get(0),
        )
        .unwrap();
    let data: serde_json::Value = serde_json::from_str(&payload).unwrap();
    let confidence = data["pitch_confidence_R"].as_f64().unwrap();
    assert!(
        (confidence - 0.35538459010256934).abs() < 1e-8,
        "{confidence}"
    );
}

#[test]
fn persists_category_feedback_for_unchanged_audio() {
    let dir = tempfile::tempdir().unwrap();
    let root = dir.path().join("Samples");
    fs::create_dir(&root).unwrap();
    let sample = root.join("Dünne Bass.wav");
    fs::write(&sample, KICK).unwrap();
    let db = dir.path().join("index.sqlite");
    let initial = output(&db, "configure", "map", &[&root]);
    let point = initial
        .lines()
        .find(|line| line.starts_with("POINT\t"))
        .unwrap();
    let path = point.split('\t').nth(1).unwrap();
    let train = |label: &str| {
        run_with_input(
            &db,
            "feedback",
            "map",
            [path.to_string(), label.to_string()],
        )
    };
    assert!(!train("INVALID").status.success());
    assert!(train("SNARE").status.success());
    assert!(train("KICK").status.success());
    let saved = output(&db, "snapshot", "map", &[]);
    let row = saved
        .lines()
        .find(|line| line.starts_with("POINT\t"))
        .unwrap();
    assert!(point_fields(row).ends_with("\tKICK\t\t\t\t\t"), "{row}");
    assert!(
        row.split('\t')
            .nth(13)
            .unwrap()
            .contains("rate=32000;channels=1;size=")
    );
    let cached = output(&db, "scan", "map", &[]);
    assert!(cached.contains("SCAN\t0\t1\t0") && cached.lines().any(|line| line == row));
    fs::write(&sample, PAD).unwrap();
    let edited = output(&db, "scan", "map", &[]);
    assert!(
        !edited
            .lines()
            .any(|line| point_fields(line).ends_with("\tKICK\t\t\t\t\t"))
    );
}

#[test]
fn persists_independent_sample_feedback_and_can_restore_auto() {
    let dir = tempfile::tempdir().unwrap();
    let root = dir.path().join("Samples");
    fs::create_dir(&root).unwrap();
    fs::write(root.join("Kick.wav"), KICK).unwrap();
    let db = dir.path().join("index.sqlite");
    let initial = output(&db, "configure", "map", &[&root]);
    let path = initial
        .lines()
        .find(|line| line.starts_with("POINT\t"))
        .unwrap()
        .split('\t')
        .nth(1)
        .unwrap();
    let train = |fields: &[&str]| {
        run_with_input(
            &db,
            "feedback",
            "map",
            std::iter::once(path.to_string()).chain(fields.iter().map(|value| value.to_string())),
        )
    };
    assert!(train(&["LOOP"]).status.success());
    let legacy = output(&db, "snapshot", "map", &[]);
    assert!(
        legacy
            .lines()
            .any(|line| point_fields(line).ends_with("\t\tLOOP\t\t\t\t"))
    );
    assert!(train(&["KICK"]).status.success());
    assert!(train(&["DRUMS", "LOOP", "2", "PHRYGIAN"]).status.success());
    let saved = output(&db, "snapshot", "map", &[]);
    assert!(
        saved
            .lines()
            .any(|line| point_fields(line).ends_with("\tDRUMS\tLOOP\t2\tPHRYGIAN\t\t"))
    );
    assert!(
        !train(&["DRUMS", "ONE_SHOT", "12", "MAJOR"])
            .status
            .success()
    );
    assert!(train(&["", "ONE_SHOT", "", ""]).status.success());
    let changed = output(&db, "scan", "map", &[]);
    assert!(
        changed
            .lines()
            .any(|line| point_fields(line).ends_with("\t\tONE_SHOT\t\t\t\t"))
    );
}

#[test]
fn feedback_without_listing_saves_and_prints_only_the_acknowledgement() {
    let dir = tempfile::tempdir().unwrap();
    let root = dir.path().join("Samples");
    fs::create_dir(&root).unwrap();
    fs::write(root.join("Kick.wav"), KICK).unwrap();
    let db = dir.path().join("index.sqlite");
    let initial = output(&db, "configure", "map", &[&root]);
    let path = initial
        .lines()
        .find(|line| line.starts_with("POINT\t"))
        .unwrap()
        .split('\t')
        .nth(1)
        .unwrap()
        .to_string();
    let quiet = run_with_input(
        &db,
        "feedback",
        "none",
        [
            path,
            "SNARE".into(),
            "ONE_SHOT".into(),
            "4".into(),
            "MAJOR".into(),
        ],
    );
    assert!(
        quiet.status.success(),
        "{}",
        String::from_utf8_lossy(&quiet.stderr)
    );
    assert_eq!(String::from_utf8_lossy(&quiet.stdout), "FEEDBACK\n");
    let saved = output(&db, "snapshot", "map", &[]);
    assert!(
        saved
            .lines()
            .any(|line| point_fields(line).ends_with("\tSNARE\tONE_SHOT\t4\tMAJOR\t\t")),
        "{saved}"
    );
}

fn point_fields(line: &str) -> String {
    line.split('\t').take(13).collect::<Vec<_>>().join("\t")
}

fn output(db: &Path, command: &str, page: &str, folders: &[&Path]) -> String {
    let output = run(db, command, page, folders);
    assert!(
        output.status.success(),
        "{}",
        String::from_utf8_lossy(&output.stderr)
    );
    String::from_utf8(output.stdout).unwrap()
}

#[test]
fn rescans_edits_and_preserves_a_missing_root() {
    let dir = tempfile::tempdir().unwrap();
    let root = dir.path().join("Sample Packs");
    let nested = root.join("Töne");
    fs::create_dir_all(&nested).unwrap();
    let sample = nested.join("Dünne Kick.WAV");
    let broken = root.join("Truncated.wav");
    fs::write(&sample, KICK).unwrap();
    fs::write(&broken, &KICK[..100]).unwrap();
    fs::write(root.join("Notes.txt"), b"ignored").unwrap();
    let db = dir.path().join("index.sqlite");

    let first = output(&db, "configure", "0", &[&root, &nested, &root]);
    let updates: Vec<_> = first
        .lines()
        .take_while(|line| line.starts_with("PROGRESS\t"))
        .collect();
    assert_eq!(updates.first(), Some(&"PROGRESS\tDISCOVER\t0"));
    assert!(updates.contains(&"PROGRESS\tPROCESS\t0\t3\t0\t3"));
    assert!(updates.contains(&"PROGRESS\tPROCESS\t3\t3\t3\t3"));
    assert_eq!(updates.last(), Some(&"PROGRESS\tSAVE"));
    assert!(first.contains("SCAN\t2\t1\t0"), "{first}");
    assert!(first.contains("INDEX\t1\t1\t0\t0\t0"), "{first}");
    assert_eq!(first.lines().filter(|l| l.starts_with("FILE\t")).count(), 1);
    assert_eq!(first.lines().filter(|l| l.starts_with("ROOT\t")).count(), 2);

    let again = output(&db, "scan", "0", &[]);
    assert!(again.contains("SCAN\t0\t3\t0"), "{again}");
    fs::write(&sample, PAD).unwrap();
    fs::remove_file(&broken).unwrap();
    let edited = output(&db, "scan", "0", &[]);
    assert!(edited.contains("SCAN\t1\t1\t0"), "{edited}");
    assert!(edited.contains("INDEX\t1\t0\t0\t0\t0"), "{edited}");
    let conn = Connection::open(&db).unwrap();
    let frames: i64 = conn
        .query_row("SELECT frames FROM files", [], |row| row.get(0))
        .unwrap();
    assert_eq!(frames, 28_800);
    drop(conn);

    let moved = dir.path().join("Disconnected");
    fs::rename(&root, &moved).unwrap();
    let offline = output(&db, "scan", "0", &[]);
    assert!(offline.contains("INDEX\t1\t0\t2\t0\t0"), "{offline}");
    let bad_config = run(&db, "configure", "0", &[&dir.path().join("unknown")]);
    assert!(!bad_config.status.success());
    let unchanged = output(&db, "snapshot", "0", &[]);
    assert!(
        unchanged.contains("ANALYSIS_RUN\tidle\tidle"),
        "invalid configuration must not start a resumable job"
    );
    assert_eq!(
        unchanged
            .lines()
            .skip_while(|line| !line.starts_with("INDEX\t"))
            .collect::<Vec<_>>()
            .join("\n")
            + "\n",
        offline
            .lines()
            .skip_while(|line| !line.starts_with("INDEX\t"))
            .collect::<Vec<_>>()
            .join("\n")
            + "\n"
    );

    let remaining = output(&db, "configure", "0", &[&nested]);
    assert!(remaining.contains("INDEX\t1\t0\t1\t0\t0"), "{remaining}");
    let cleared = output(&db, "configure", "0", &[]);
    assert!(cleared.contains("INDEX\t0\t0\t0\t0\t0"), "{cleared}");
}

#[test]
fn pages_a_consistent_snapshot_during_a_write() {
    let dir = tempfile::tempdir().unwrap();
    let root = dir.path().join("Samples");
    fs::create_dir(&root).unwrap();
    for index in 0..97 {
        fs::write(root.join(format!("{index:03}.wav")), KICK).unwrap();
    }
    let db = dir.path().join("index.sqlite");
    let first = output(&db, "configure", "0", &[&root]);
    assert!(first.contains("INDEX\t97\t0\t0\t0\t1"));
    assert_eq!(
        first.lines().filter(|l| l.starts_with("FILE\t")).count(),
        96
    );

    let map = output(&db, "snapshot", "map", &[]);
    let points: Vec<_> = map
        .lines()
        .filter(|line| line.starts_with("POINT\t"))
        .collect();
    assert_eq!(points.len(), 97);
    assert!(points.iter().all(|line| {
        let fields: Vec<_> = line.split('\t').collect();
        fields[2..4] == ["12800", "32000"] && fields[4].len() == 38 * 8
    }));
    assert!(!map.lines().any(|line| line.starts_with("FILE\t")));

    let conn = Connection::open(&db).unwrap();
    conn.execute_batch("BEGIN IMMEDIATE; UPDATE files SET frames = NULL;")
        .unwrap();
    let last = output(&db, "snapshot", "20", &[]);
    assert!(last.contains("INDEX\t97\t0\t0\t1\t1"));
    assert_eq!(last.lines().filter(|l| l.starts_with("FILE\t")).count(), 1);
    conn.execute_batch("ROLLBACK;").unwrap();
}

#[test]
fn upgrades_version_one_and_backfills_features_once() {
    let dir = tempfile::tempdir().unwrap();
    let root = dir.path().join("Samples");
    fs::create_dir(&root).unwrap();
    fs::write(root.join("Kick.wav"), KICK).unwrap();
    fs::write(root.join("Unrelated name.wav"), KICK).unwrap();
    fs::write(root.join("Pad.wav"), PAD).unwrap();
    let db = dir.path().join("index.sqlite");
    output(&db, "configure", "map", &[&root]);
    let conn = Connection::open(&db).unwrap();
    conn.execute_batch(
        "ALTER TABLE files DROP COLUMN sound;
        ALTER TABLE files DROP COLUMN sample_form;
        ALTER TABLE files DROP COLUMN tonal; PRAGMA user_version=1;",
    )
    .unwrap();
    drop(conn);

    let legacy = output(&db, "snapshot", "map", &[]);
    let rows = |map: &str| {
        map.lines()
            .filter(|line| line.starts_with("POINT\t"))
            .map(|line| line.split('\t').nth(4).unwrap().to_string())
            .collect::<Vec<_>>()
    };
    assert_eq!(rows(&legacy), vec![""; 3]);
    let updated = output(&db, "scan", "map", &[]);
    assert!(updated.contains("SCAN\t3\t0\t0"));
    let descriptors = rows(&updated);
    assert_eq!(descriptors.len(), 3);
    assert_eq!(descriptors[0].len(), 38 * 8);
    assert_eq!(descriptors[0], descriptors[2]);
    assert_ne!(descriptors[0], descriptors[1]);
    let cached = output(&db, "scan", "map", &[]);
    assert!(cached.contains("SCAN\t0\t3\t0"));
    assert_eq!(rows(&cached), descriptors);
}

#[test]
fn separates_repeated_attacks_from_single_hits_with_the_same_length() {
    let dir = tempfile::tempdir().unwrap();
    let root = dir.path().join("Samples");
    fs::create_dir(&root).unwrap();
    let wave = |beats: &[usize], sustained: bool| {
        let frames = 64_000;
        let mut bytes = KICK[..44].to_vec();
        bytes[4..8].copy_from_slice(&(frames * 2 + 36u32).to_le_bytes());
        bytes[40..44].copy_from_slice(&(frames * 2).to_le_bytes());
        for i in 0..frames as usize {
            let frame = beats
                .iter()
                .find_map(|&beat| i.checked_sub(beat).filter(|time| *time < 4_800));
            let sample = if sustained {
                (15000. * (std::f32::consts::TAU * 220. * i as f32 / 32_000.).sin()) as i16
            } else if let Some(frame) = frame {
                i16::from_le_bytes([KICK[44 + frame * 2], KICK[45 + frame * 2]])
            } else {
                0
            };
            bytes.extend_from_slice(&sample.to_le_bytes());
        }
        bytes
    };
    fs::write(
        root.join("01.wav"),
        wave(&[0, 16_000, 32_000, 48_000], false),
    )
    .unwrap();
    fs::write(root.join("02.wav"), wave(&[0], false)).unwrap();
    fs::write(root.join("03.wav"), wave(&[], true)).unwrap();
    let db = dir.path().join("index.sqlite");
    output(&db, "configure", "map", &[&root]);
    let conn = Connection::open(&db).unwrap();
    conn.execute_batch(
        "ALTER TABLE files DROP COLUMN sample_form;
                        ALTER TABLE files DROP COLUMN tonal; PRAGMA user_version=2;",
    )
    .unwrap();
    drop(conn);

    let forms = |map: &str| {
        map.lines()
            .filter(|line| line.starts_with("POINT\t"))
            .map(|line| line.split('\t').nth(5).unwrap().to_string())
            .collect::<Vec<_>>()
    };
    let legacy = output(&db, "snapshot", "map", &[]);
    assert_eq!(forms(&legacy), vec![""; 3]);
    assert!(
        legacy
            .lines()
            .filter(|line| line.starts_with("POINT\t"))
            .all(|line| line.split('\t').nth(4).unwrap().len() == 38 * 8)
    );
    let classified = output(&db, "scan", "map", &[]);
    assert!(classified.contains("SCAN\t3\t0\t0"));
    assert_eq!(forms(&classified), vec!["2", "1", "0"]);
    assert!(output(&db, "scan", "map", &[]).contains("SCAN\t0\t3\t0"));
}

#[test]
fn upgrades_type_index_and_separates_notes_from_modal_keys() {
    let dir = tempfile::tempdir().unwrap();
    let root = dir.path().join("Samples");
    fs::create_dir(&root).unwrap();
    let write = |name: &str, phrase: &[(i32, f32)]| {
        let mut bytes = KICK[..44].to_vec();
        for &(midi, duration) in phrase {
            let hz = 440.0 * 2.0_f32.powf((midi - 69) as f32 / 12.);
            let frames = (duration * 32_000.) as usize;
            for frame in 0..frames {
                let phase = std::f32::consts::TAU * hz * frame as f32 / 32_000.;
                let fade = (frame as f32 / 150.)
                    .min((frames - frame) as f32 / 400.)
                    .min(1.);
                let sample = (14_000. * phase.sin() * fade) as i16;
                bytes.extend_from_slice(&sample.to_le_bytes());
            }
        }
        let size = bytes.len() as u32;
        bytes[4..8].copy_from_slice(&(size - 8).to_le_bytes());
        bytes[40..44].copy_from_slice(&(size - 44).to_le_bytes());
        fs::write(root.join(name), bytes).unwrap();
    };
    write("01.wav", &[(38, 0.3)]);
    write(
        "02.wav",
        &[
            (50, 0.45),
            (51, 0.19),
            (53, 0.26),
            (57, 0.19),
            (55, 0.19),
            (58, 0.21),
            (60, 0.23),
            (57, 0.16),
            (53, 0.16),
            (51, 0.19),
            (50, 0.48),
        ],
    );
    let db = dir.path().join("index.sqlite");
    output(&db, "configure", "map", &[&root]);
    let conn = Connection::open(&db).unwrap();
    conn.execute_batch("ALTER TABLE files DROP COLUMN tonal; PRAGMA user_version=3;")
        .unwrap();
    drop(conn);
    let legacy = output(&db, "snapshot", "map", &[]);
    let tonal = |map: &str| {
        map.lines()
            .filter(|line| line.starts_with("POINT\t"))
            .map(|line| line.split('\t').nth(6).unwrap().to_string())
            .collect::<Vec<_>>()
    };
    assert_eq!(tonal(&legacy), vec![""; 2]);
    assert!(
        legacy
            .lines()
            .filter(|line| line.starts_with("POINT\t"))
            .all(|line| !line.split('\t').nth(5).unwrap().is_empty())
    );
    let indexed = output(&db, "scan", "map", &[]);
    assert_eq!(tonal(&indexed), vec!["3", "30"]);
    assert!(output(&db, "scan", "map", &[]).contains("SCAN\t0\t2\t0"));
}
