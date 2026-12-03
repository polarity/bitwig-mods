use rusqlite::Connection;
use std::{
    fs,
    io::Write,
    path::Path,
    process::{Command, Stdio},
};

fn sequence() -> Vec<u8> {
    let kick = include_bytes!("../../package/demo/Kick 1.wav");
    let mut pcm = vec![0i16; 32_000 * 4];
    for onset in (0..pcm.len()).step_by(16_000) {
        for (frame, sample) in kick[44..].as_chunks::<2>().0.iter().enumerate() {
            if onset + frame >= pcm.len() {
                break;
            }
            pcm[onset + frame] = i16::from_le_bytes(*sample);
        }
    }
    let mut wave = kick[..44].to_vec();
    for sample in pcm {
        wave.extend(sample.to_le_bytes());
    }
    let size = wave.len() as u32;
    wave[4..8].copy_from_slice(&(size - 8).to_le_bytes());
    wave[40..44].copy_from_slice(&(size - 44).to_le_bytes());
    wave
}

fn run(db: &Path, command: &str, engine: &str, input: &str) -> String {
    let mut child = Command::new(env!("CARGO_BIN_EXE_sample-clusters-indexer"))
        .env("SAMPLE_CLUSTERS_ANALYZER", engine)
        .args([db.as_os_str(), command.as_ref(), "map".as_ref()])
        .stdin(Stdio::piped())
        .stdout(Stdio::piped())
        .stderr(Stdio::piped())
        .spawn()
        .unwrap();
    child
        .stdin
        .take()
        .unwrap()
        .write_all(input.as_bytes())
        .unwrap();
    let result = child.wait_with_output().unwrap();
    assert!(
        result.status.success(),
        "{}",
        String::from_utf8_lossy(&result.stderr)
    );
    String::from_utf8(result.stdout).unwrap()
}

#[test]
fn cached_bass_snapshot_preserves_native_and_transient_caches_and_corrections() {
    let temp = tempfile::tempdir().unwrap();
    let root = temp.path().join("Samples");
    fs::create_dir(&root).unwrap();
    for name in ["Kick.wav", "Pad.wav"] {
        fs::write(root.join(name), sequence()).unwrap();
    }
    let db = temp.path().join("test.sqlite");
    run(
        &db,
        "configure",
        "none",
        &format!("{}\n", hex::encode(root.to_str().unwrap())),
    );
    let conn = Connection::open(&db).unwrap();
    let mut scores = vec![0.; 29];
    scores[15] = 0.9;
    scores[0] = 0.1;
    let payload = serde_json::json!({"status":"succeeded","classes_VS":["Loop"],
        "category_signature_VR":scores,"base_note_R":38.,"pitch_confidence_R":0.85,
        "harmonicity_R":0.74,"base_note_confidence_R":0.0})
    .to_string();
    conn.execute("INSERT INTO audio_analysis SELECT path,size,modified_ns,'fixture',?1,'OTHER',2,0,NULL FROM files",[&payload]).unwrap();
    conn.execute("INSERT INTO loop_analysis SELECT path,size,modified_ns,engine_key,'transients-v1',NULL,'{}' FROM audio_analysis",[]).unwrap();
    let snapshot = run(&db, "snapshot", "none", "");
    assert!(
        snapshot
            .lines()
            .filter(|l| l.starts_with("POINT\t"))
            .all(|l| l.split('\t').nth(11) == Some("BASS"))
    );
    assert!(!snapshot.contains("PROGRESS\tNATIVE"));
    assert_eq!(
        conn.query_row(
            "SELECT count(*) FROM audio_analysis WHERE category='OTHER' AND payload=?1",
            [&payload],
            |r| r.get::<_, usize>(0)
        )
        .unwrap(),
        2
    );
    assert_eq!(conn.query_row("SELECT count(*) FROM loop_analysis WHERE revision='transients-v1' AND category IS NULL AND evidence='{}'",[],|r|r.get::<_,usize>(0)).unwrap(),2);
    // A prior positive drum decision has precedence over the new bass projection.
    conn.execute(
        "UPDATE loop_analysis SET category='DRUMS' WHERE path=?1",
        [root.join("Kick.wav").to_str().unwrap()],
    )
    .unwrap();
    assert!(
        run(&db, "snapshot", "none", "")
            .lines()
            .any(|l| l.starts_with("POINT\t") && l.split('\t').nth(11) == Some("DRUMS"))
    );
    let corrected = run(
        &db,
        "feedback",
        "none",
        &format!(
            "{}\nPAD\n\n\n\n",
            hex::encode(root.join("Pad.wav").to_str().unwrap())
        ),
    );
    assert!(
        corrected
            .lines()
            .any(|l| l.starts_with("POINT\t") && l.split('\t').nth(7) == Some("PAD"))
    );
    conn.execute("UPDATE audio_analysis SET category='LEAD'", [])
        .unwrap();
    assert!(
        run(&db, "snapshot", "none", "")
            .lines()
            .filter(|l| l.starts_with("POINT\t"))
            .all(|l| l.split('\t').nth(11) == Some("LEAD"))
    );
}

#[test]
#[ignore = "requires SAMPLE_CLUSTERS_TEST_ANALYZER"]
fn transient_pass_backfills_without_reanalysis_and_preserves_corrections() {
    let engine = std::env::var("SAMPLE_CLUSTERS_TEST_ANALYZER").unwrap();
    let temp = tempfile::tempdir().unwrap();
    let root = temp.path().join("Bass Pad F# Minor");
    fs::create_dir(&root).unwrap();
    let wave = sequence();
    for name in ["Tonal C1.wav", "Snare Loop.wav"] {
        fs::write(root.join(name), &wave).unwrap();
    }
    let db = temp.path().join("test.sqlite");
    run(
        &db,
        "configure",
        &engine,
        &format!("{}\n", hex::encode(root.to_str().unwrap())),
    );
    let conn = Connection::open(&db).unwrap();
    // Simulate an existing native cache: the new pass must not modify it.
    conn.execute("UPDATE audio_analysis SET form=2,category='OTHER'", [])
        .unwrap();
    conn.execute("DELETE FROM loop_analysis", []).unwrap();
    let before: Vec<String> = conn
        .prepare("SELECT payload FROM audio_analysis ORDER BY path")
        .unwrap()
        .query_map([], |r| r.get(0))
        .unwrap()
        .collect::<rusqlite::Result<_>>()
        .unwrap();
    let result = run(&db, "analyze", &engine, "");
    assert!(result.contains("PROGRESS\tNATIVE\t2\t2"));
    let rows: Vec<(Option<String>, String)> = conn
        .prepare("SELECT category,evidence FROM loop_analysis ORDER BY path")
        .unwrap()
        .query_map([], |r| Ok((r.get(0)?, r.get(1)?)))
        .unwrap()
        .collect::<rusqlite::Result<_>>()
        .unwrap();
    assert_eq!(rows.len(), 2);
    assert_eq!(
        rows[0], rows[1],
        "audio evidence must ignore contradictory filenames"
    );
    assert_eq!(rows[0].0.as_deref(), Some("DRUMS"));
    let full: serde_json::Value = serde_json::from_str(&rows[0].1).unwrap();
    assert_eq!(full["category_ids"].as_array().unwrap().len(), 29);
    assert_eq!(
        full["signatures"].as_array().unwrap().len(),
        full["expected"].as_u64().unwrap() as usize
    );
    assert!(
        full["signatures"]
            .as_array()
            .unwrap()
            .iter()
            .all(|row| row.as_array().unwrap().len() == 29)
    );
    assert_eq!(
        full["descriptors"].as_array().unwrap().len(),
        full["signatures"].as_array().unwrap().len()
    );
    let after: Vec<String> = conn
        .prepare("SELECT payload FROM audio_analysis ORDER BY path")
        .unwrap()
        .query_map([], |r| r.get(0))
        .unwrap()
        .collect::<rusqlite::Result<_>>()
        .unwrap();
    assert_eq!(before, after);
    assert!(!run(&db, "analyze", &engine, "").contains("PROGRESS\tNATIVE"));
    // Classification changes consume retained signatures, never regenerate the excerpts.
    conn.execute(
        "UPDATE loop_decisions SET decision_revision='previous-rules',category='VOICE'",
        [],
    )
    .unwrap();
    let reevaluated = run(&db, "analyze", &engine, "");
    assert!(reevaluated.contains("PROGRESS\tRECLASSIFY\t2"));
    assert!(!reevaluated.contains("PROGRESS\tNATIVE"));
    assert_eq!(
        conn.query_row(
            "SELECT count(*) FROM loop_decisions WHERE category='DRUMS'",
            [],
            |r| r.get::<_, usize>(0)
        )
        .unwrap(),
        2
    );
    let retained: String = conn
        .query_row(
            "SELECT evidence FROM loop_analysis ORDER BY path LIMIT 1",
            [],
            |r| r.get(0),
        )
        .unwrap();
    assert_eq!(retained, rows[0].1);
    assert!(
        run(&db, "snapshot", &engine, "")
            .lines()
            .filter(|l| l.starts_with("POINT\t"))
            .all(|l| l.split('\t').nth(11) == Some("DRUMS"))
    );
    let sample = root.join("Tonal C1.wav");
    let feedback = format!("{}\nBASS\n\n\n\n", hex::encode(sample.to_str().unwrap()));
    let corrected = run(&db, "feedback", &engine, &feedback);
    assert!(
        corrected
            .lines()
            .any(|l| l.starts_with("POINT\t") && l.split('\t').nth(7) == Some("BASS"))
    );
    // A changed adapter revision retries the pass without invalidating native payloads.
    conn.execute("UPDATE loop_analysis SET revision='old'", [])
        .unwrap();
    assert!(run(&db, "analyze", &engine, "").contains("PROGRESS\tNATIVE"));
    assert_eq!(
        conn.query_row(
            "SELECT count(*) FROM loop_analysis WHERE category='DRUMS'",
            [],
            |r| r.get::<_, usize>(0)
        )
        .unwrap(),
        2
    );
    // Preserve trusted legacy drums without requiring full signatures that were never saved.
    conn.execute(
        "UPDATE loop_analysis SET revision='transients-v1',evidence='{}',category='DRUMS'",
        [],
    )
    .unwrap();
    conn.execute("DELETE FROM loop_decisions", []).unwrap();
    assert!(!run(&db, "analyze", &engine, "").contains("PROGRESS\tNATIVE"));
    assert!(
        run(&db, "snapshot", &engine, "")
            .lines()
            .filter(|l| l.starts_with("POINT\t"))
            .all(|l| l.split('\t').nth(11) == Some("DRUMS"))
    );
    conn.execute(
        "UPDATE loop_analysis SET category=NULL WHERE path=?1",
        [sample.to_str().unwrap()],
    )
    .unwrap();
    let upgraded = run(&db, "analyze", &engine, "");
    assert!(upgraded.contains("PROGRESS\tNATIVE\t0\t1\tLOOPS\t1"));
    assert_eq!(conn.query_row("SELECT count(*) FROM loop_analysis WHERE revision='transients-v1' AND category='DRUMS'",[],|r|r.get::<_,usize>(0)).unwrap(),1);
}

#[test]
#[ignore = "requires SAMPLE_CLUSTERS_TEST_ANALYZER"]
fn tonal_and_mixed_audio_are_not_promoted_by_rhythm_alone() {
    let engine = std::env::var("SAMPLE_CLUSTERS_TEST_ANALYZER").unwrap();
    let temp = tempfile::tempdir().unwrap();
    let root = temp.path().join("Samples");
    fs::create_dir(&root).unwrap();
    let drums = sequence();
    for (i, hz) in [82.41_f64, 220., 440.].into_iter().enumerate() {
        for mixed in [false, true] {
            let mut wave = drums[..44].to_vec();
            for frame in 0..128_000 {
                let beat = frame / 16_000;
                let offset = frame % 16_000;
                let frequency = hz * [1., 1.25, 1.5, 1.125][beat % 4];
                let phase = std::f64::consts::TAU * frequency * frame as f64 / 32_000.;
                let envelope = (offset as f64 / 160.).min(1.) * (-(offset as f64) / 16000.).exp();
                let tone = (phase.sin() + 0.35 * (2. * phase).sin() + 0.15 * (3. * phase).sin())
                    * envelope;
                let hit =
                    i16::from_le_bytes(drums[44 + frame * 2..46 + frame * 2].try_into().unwrap())
                        as f64
                        / 32768.;
                let sample = if mixed {
                    0.50 * tone + 0.35 * hit
                } else {
                    0.6 * tone
                };
                wave.extend(((sample.clamp(-1., 1.) * 32767.) as i16).to_le_bytes());
            }
            fs::write(root.join(format!("{i}-{mixed}.wav")), wave).unwrap();
        }
    }
    let db = temp.path().join("test.sqlite");
    run(
        &db,
        "configure",
        &engine,
        &format!("{}\n", hex::encode(root.to_str().unwrap())),
    );
    let conn = Connection::open(&db).unwrap();
    conn.execute("UPDATE audio_analysis SET form=2,category='OTHER'", [])
        .unwrap();
    conn.execute("DELETE FROM loop_analysis", []).unwrap();
    run(&db, "analyze", &engine, "");
    let rows: Vec<(Option<String>, String)> = conn
        .prepare("SELECT category,evidence FROM loop_analysis")
        .unwrap()
        .query_map([], |r| Ok((r.get(0)?, r.get(1)?)))
        .unwrap()
        .collect::<rusqlite::Result<_>>()
        .unwrap();
    assert_eq!(rows.len(), 6);
    for (category, evidence) in rows {
        assert_ne!(
            category.as_deref(),
            Some("DRUMS"),
            "Tonal dominance is not drum evidence: {evidence}"
        );
        let detail: serde_json::Value = serde_json::from_str(&evidence).unwrap();
        assert!(detail["error"].is_null(), "{evidence}");
        assert!(
            detail["events"].as_array().unwrap().len() >= 4,
            "Test must exercise the consensus gate"
        );
    }
}
