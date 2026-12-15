//! Audio-only classification with our bundled, source-built AFEC-derived analyzer.
use rusqlite::{Connection, params};
use serde_json::Value;
use sha2::{Digest, Sha256};
use std::collections::{BTreeMap, BTreeSet};
use std::fs;
use std::io::{Read, Write};
use std::path::{Path, PathBuf};
use std::process::Command;
use std::time::UNIX_EPOCH;

type Result<T> = std::result::Result<T, Box<dyn std::error::Error>>;
const BATCH: usize = 64;

pub fn category(value: &str) -> &'static str {
    match value {
        "Perc Bongos & Congas" => "BONGO",
        "Perc Claps" => "CLAP",
        "Perc Cymbal Crashes" => "CRASH",
        "Perc Cymbal Rides" => "RIDE",
        "Perc Hats & Shakers" => "HAT",
        "Perc Kicks" => "KICK",
        "Perc Metal Hits" => "METAL",
        "Perc Snares" => "SNARE",
        "Perc Snips & Snaps" => "SNAP",
        "Perc Toms" => "TOM",
        "Perc Vibraslap & Guiro" => "GUIRO",
        "Perc Vinyl Scratches" => "SCRATCH",
        "Perc Wood Hits" => "WOOD",
        "Perc Zaps & Blips" => "ZAP",
        "Tone Bass & LowKeys" => "BASS",
        "Tone Blips & HighKeys" => "HIGH_KEY",
        "Tone Leads & MidHiKeys" => "LEAD",
        "Tone Pads & Textures" => "PAD",
        "Tone Stabs & Orch. Hits" => "STAB",
        "Tone Triangles & Bells" => "BELL",
        "Tone Voice & Acapella" => "VOICE",
        "XFX Breaks & Smashes" => "BREAK",
        "XFX Cracks & Rustle" => "CRACK",
        "XFX Explosions & Shots" => "EXPLOSION",
        "XFX Nature & Athmospheric" => "NATURE",
        "XFX Noise & Distortion" => "NOISE",
        "XFX Sweeps & Lasers" => "SWEEP",
        "XFX Whooshes & Whips" => "WHOOSH",
        _ => "OTHER",
    }
}

pub fn valid_category(value: &str) -> bool {
    matches!(
        value,
        "KICK"
            | "SNARE"
            | "HAT"
            | "CYMBAL"
            | "BASS"
            | "LEAD"
            | "PAD"
            | "FX"
            | "PERCUSSION"
            | "LOOP"
            | "CLAP"
            | "OTHER"
            | "DRUMS"
            | "BONGO"
            | "CRASH"
            | "RIDE"
            | "METAL"
            | "SNAP"
            | "TOM"
            | "GUIRO"
            | "SCRATCH"
            | "WOOD"
            | "ZAP"
            | "HIGH_KEY"
            | "STAB"
            | "BELL"
            | "VOICE"
            | "BREAK"
            | "CRACK"
            | "EXPLOSION"
            | "NATURE"
            | "NOISE"
            | "SWEEP"
            | "WHOOSH"
    )
}

pub fn schema(connection: &Connection) -> rusqlite::Result<()> {
    connection.execute_batch(
        "CREATE TABLE IF NOT EXISTS audio_analysis (
        path TEXT PRIMARY KEY NOT NULL, size INTEGER NOT NULL, modified_ns INTEGER NOT NULL,
        engine_key TEXT NOT NULL, payload TEXT NOT NULL, category TEXT, form INTEGER,
        note INTEGER, features BLOB
    ) WITHOUT ROWID;",
    )
}

pub struct Engine {
    pub(crate) executable: PathBuf,
    pub key: String,
}

pub fn engine() -> Result<Option<Engine>> {
    let executable = match std::env::var_os("SAMPLE_CLUSTERS_ANALYZER") {
        Some(value) if value == "none" => return Ok(None),
        Some(value) => PathBuf::from(value),
        None => std::env::current_exe()?
            .parent()
            .ok_or("Missing indexer directory")?
            .join("analyzer")
            .join(format!(
                "sample-clusters-analyzer{}",
                std::env::consts::EXE_SUFFIX
            )),
    };
    if !executable.is_file() {
        if std::env::var_os("SAMPLE_CLUSTERS_ANALYZER").is_some() {
            return Err("Configured standalone analyzer does not exist".into());
        }
        return Ok(None);
    }
    Ok(Some(engine_for(executable)?))
}

fn engine_for(executable: PathBuf) -> Result<Engine> {
    let parent = executable.parent().ok_or("Missing analyzer directory")?;
    // Installation paths and extraction timestamps are not analysis revisions.
    // Bump this namespace when extraction settings or descriptor semantics change.
    let mut key = String::from("afec-standalone-sqlite-v2");
    for (label, file) in [
        ("analyzer", executable.clone()),
        ("loop-model", parent.join("Models/OneShot-vs-Loops.model")),
        (
            "categories-model",
            parent.join("Models/OneShot-Categories.model"),
        ),
    ] {
        let mut input = fs::File::open(file)?;
        let mut digest = Sha256::new();
        let mut buffer = [0; 65536];
        loop {
            let count = input.read(&mut buffer)?;
            if count == 0 {
                break;
            }
            digest.update(&buffer[..count]);
        }
        key.push_str(&format!("|{label}:{}", hex::encode(digest.finalize())));
    }
    Ok(Engine { executable, key })
}

/// SQL condition on `audio_analysis a`: the cached result is final. `?2` is `legacy_timeout()`.
/// Successful rows are decided by `category` alone, so their large payloads are not searched.
const FINAL: &str = "(a.category IS NOT NULL OR instr(a.payload, ?2) = 0)";

fn legacy_timeout() -> String {
    format!(
        "\"status\":\"{}\"",
        crate::analyzer_process::LEGACY_TIMEOUT_STATUS
    )
}

pub fn pending(connection: &Connection, engine: &Engine) -> rusqlite::Result<usize> {
    let mut query = connection.prepare(&format!(
        "SELECT f.path FROM files f WHERE NOT EXISTS
        (SELECT 1 FROM audio_analysis a WHERE a.path=f.path AND a.size=f.size
          AND a.modified_ns=f.modified_ns AND a.engine_key=?1 AND {FINAL})"
    ))?;
    let rows = query.query_map(params![engine.key, legacy_timeout()], |r| {
        r.get::<_, String>(0)
    })?;
    let mut count = 0;
    for path in rows {
        let path = path?;
        if eligible(&path) && Path::new(&path).is_file() {
            count += 1;
        }
    }
    Ok(count + crate::loop_categories::pending(connection, engine)?)
}

pub fn eligible(path: &str) -> bool {
    if Path::new(path)
        .file_name()
        .is_some_and(|name| name.to_string_lossy().starts_with("._"))
    {
        let mut header = [0; 4];
        if fs::File::open(path)
            .and_then(|mut file| file.read_exact(&mut header))
            .is_ok()
            && matches!(u32::from_be_bytes(header), 0x00051607 | 0x00051600)
        {
            return false;
        }
    }
    true
}

pub fn supported(path: &Path) -> bool {
    path.extension().and_then(|v| v.to_str()).is_some_and(|v| {
        [
            "aif", "aifc", "aiff", "fla", "flac", "mp2", "mp3", "ogg", "oga", "opus", "wav", "wv",
            "aac", "ac3", "m4a", "mp4a", "snd", "wma",
        ]
        .iter()
        .any(|e| v.eq_ignore_ascii_case(e))
    })
}

struct Prediction {
    category: &'static str,
    form: u8,
    note: u8,
    features: Vec<u8>,
}

fn prediction(data: &Value) -> Result<Option<Prediction>> {
    if data["status"].as_str() != Some("succeeded") {
        return Ok(None);
    }
    let class = data["classes_VS"]
        .as_array()
        .and_then(|v| v.first())
        .and_then(Value::as_str);
    let form = match class {
        Some("Loop") => 2,
        Some("OneShot") => 1,
        _ => return Err("Standalone analyzer did not return a known primary class".into()),
    };
    let label = data["categories_VS"]
        .as_array()
        .and_then(|v| v.first())
        .and_then(Value::as_str)
        .unwrap_or("None");
    let category = category(label);
    if category == "OTHER" && label != "None" {
        return Err("Unsupported Standalone analyzer category".into());
    }
    let signatures = data["category_signature_VR"]
        .as_array()
        .ok_or("Missing Standalone analyzer category signature")?;
    let spectrum = data["spectrum_features_VR"]
        .as_array()
        .ok_or("Missing Standalone analyzer spectrum features")?;
    if signatures.len() != 29 || spectrum.len() != 5 {
        return Err("Unsupported Standalone analyzer descriptor dimensions".into());
    }
    let mut vector = Vec::with_capacity(38);
    for value in signatures.iter().chain(spectrum) {
        let number = value
            .as_f64()
            .filter(|v| v.is_finite())
            .ok_or("Invalid Standalone analyzer descriptor")?;
        vector.push(number.clamp(-1., 1.) as f32);
    }
    for field in ["brightness_R", "harmonicity_R", "noisiness_R"] {
        vector.push(
            data[field]
                .as_f64()
                .filter(|v| v.is_finite())
                .ok_or("Missing Standalone analyzer acoustic descriptor")?
                .clamp(0., 1.) as f32,
        );
    }
    let seconds = data["file_length_R"]
        .as_f64()
        .filter(|v| v.is_finite() && *v > 0.)
        .ok_or("Invalid Standalone analyzer duration")?;
    vector.push(((seconds.max(0.01).log10() + 2.) / 5.).clamp(0., 1.) as f32);
    let note = match (
        data["base_note_R"].as_f64(),
        data["base_note_confidence_R"].as_f64(),
    ) {
        (Some(note), Some(confidence)) if note.is_finite() && confidence >= 0.5 => {
            (note.round() as i32).rem_euclid(12) as u8 + 1
        }
        _ => 0,
    };
    Ok(Some(Prediction {
        category,
        form,
        note,
        features: vector.into_iter().flat_map(f32::to_le_bytes).collect(),
    }))
}

fn path_key(path: &str) -> String {
    let normalized = path.replace('\\', "/");
    if cfg!(windows) {
        normalized.to_lowercase()
    } else {
        normalized
    }
}

pub(crate) fn read_descriptors(path: &Path) -> Result<Vec<Value>> {
    let db = Connection::open_with_flags(path, rusqlite::OpenFlags::SQLITE_OPEN_READ_ONLY)?;
    let mut statement = db.prepare("SELECT * FROM assets ORDER BY filename")?;
    let names: Vec<_> = statement
        .column_names()
        .into_iter()
        .map(str::to_owned)
        .collect();
    let mut rows = statement.query([])?;
    let mut result = Vec::new();
    while let Some(row) = rows.next()? {
        let mut data = serde_json::Map::new();
        for (i, name) in names.iter().enumerate() {
            use rusqlite::types::ValueRef;
            let value = match row.get_ref(i)? {
                ValueRef::Null => Value::Null,
                ValueRef::Integer(n) => Value::from(n),
                ValueRef::Real(n) => Value::from(n),
                ValueRef::Text(s) => {
                    let text = std::str::from_utf8(s)?;
                    if name.ends_with("_VR") || name.ends_with("_VS") || name.ends_with("_VVR") {
                        serde_json::from_str(text)?
                    } else {
                        Value::from(text)
                    }
                }
                ValueRef::Blob(_) => return Err("Unsupported high-level analyzer field".into()),
            };
            data.insert(name.clone(), value);
        }
        // AFEC exposes these five spectral descriptors as individual scalar columns.
        data.insert(
            "spectrum_features_VR".into(),
            Value::Array(
                [
                    "spectral_flatness_R",
                    "spectral_flux_R",
                    "spectral_contrast_R",
                    "spectral_complexity_R",
                    "spectral_inharmonicity_R",
                ]
                .iter()
                .map(|name| data.get(*name).cloned().unwrap_or(Value::Null))
                .collect(),
            ),
        );
        result.push(Value::Object(data));
    }
    Ok(result)
}

type Candidate = (String, i64, i64);

fn store_results(
    connection: &mut Connection,
    engine: &Engine,
    batch: &[Candidate],
    data: Vec<Value>,
) -> Result<usize> {
    let requested: BTreeMap<_, _> = batch
        .iter()
        .map(|(p, s, m)| (path_key(p), (p.as_str(), *s, *m)))
        .collect();
    let mut returned = BTreeSet::new();
    let transaction = connection.transaction()?;
    for data in data {
        let returned_path = data["filename"]
            .as_str()
            .ok_or("Analyzer result lacks a filename")?;
        let &(path, size, modified) = requested
            .get(&path_key(returned_path))
            .ok_or("Analyzer returned an unexpected file")?;
        if !returned.insert(path.to_owned()) {
            return Err("Standalone analyzer returned a duplicate file".into());
        }
        let line = serde_json::to_string(&data)?;
        let stamp = fs::metadata(path)?;
        let nanos = i64::try_from(stamp.modified()?.duration_since(UNIX_EPOCH)?.as_nanos())?;
        if stamp.len() != size as u64 || nanos != modified {
            return Err("Audio changed during Standalone analyzer analysis; retry Rescan".into());
        }
        let parsed = prediction(&data)?;
        let (category, form, note, features) = match parsed {
            Some(p) => (
                Some(p.category),
                Some(p.form),
                Some(p.note),
                Some(p.features),
            ),
            None => (None, None, None, None),
        };
        transaction.execute("INSERT INTO audio_analysis(path,size,modified_ns,engine_key,payload,category,form,note,features)
                VALUES(?1,?2,?3,?4,?5,?6,?7,?8,?9) ON CONFLICT(path) DO UPDATE SET
                size=excluded.size,modified_ns=excluded.modified_ns,engine_key=excluded.engine_key,payload=excluded.payload,
                category=excluded.category,form=excluded.form,note=excluded.note,features=excluded.features",
                params![path,size,modified,engine.key,line,category,form,note,features])?;
        if category.is_some() {
            let rate = data["file_sample_rate_R"]
                .as_u64()
                .filter(|v| *v > 0 && *v <= 768000)
                .ok_or("Invalid Standalone analyzer sample rate")?;
            let channels = data["file_channel_count_R"]
                .as_u64()
                .filter(|v| *v > 0 && *v <= 256)
                .ok_or("Invalid Standalone analyzer channels")?;
            let seconds = data["file_length_R"]
                .as_f64()
                .ok_or("Missing Standalone analyzer duration")?;
            transaction.execute(
                "UPDATE files SET frames=coalesce(frames,?2),sample_rate=coalesce(sample_rate,?3),
                    channels=coalesce(channels,?4),error=NULL WHERE path=?1",
                params![path, (seconds * rate as f64).round() as i64, rate, channels],
            )?;
        }
    }
    transaction.commit()?;
    Ok(returned.len())
}

fn run_job(
    engine: &Engine,
    batch: &[Candidate],
    folder: &Path,
    name: &str,
    jobs: usize,
    limit: std::time::Duration,
) -> Result<(crate::analyzer_process::Outcome, Vec<Value>)> {
    let paths = folder.join("paths.txt");
    let results = folder.join(format!("{name}.sqlite"));
    let mut file = fs::File::create(&paths)?;
    for (path, _, _) in batch {
        if path.contains(['\n', '\r']) {
            return Err("Standalone analyzer file list cannot contain line breaks".into());
        }
        writeln!(file, "{path}")?;
    }
    drop(file);
    let mut command = Command::new(&engine.executable);
    command
        .args(["--level", "high", "--jobs", &jobs.to_string(), "--out"])
        .arg(&results)
        .arg("--paths-file")
        .arg(&paths);
    let outcome = crate::analyzer_process::run(&mut command, limit)?;
    let data = if results.exists() {
        match read_descriptors(&results) {
            Ok(data) => data,
            Err(_) if !outcome.success() => Vec::new(),
            Err(error) => return Err(error),
        }
    } else {
        Vec::new()
    };
    Ok((outcome, data))
}

fn progress(out: &mut impl Write, done: usize, total: usize, cached: usize) -> Result<()> {
    writeln!(out, "PROGRESS\tNATIVE\t{done}\t{total}\tAUDIO\t{cached}")?;
    out.flush()?;
    Ok(())
}

pub fn analyze(connection: &mut Connection, out: &mut impl Write) -> Result<()> {
    let Some(engine) = engine()? else {
        return Ok(());
    };
    writeln!(out, "PROGRESS\tRESTORE")?;
    out.flush()?;
    let mut candidates = Vec::new();
    // Audio length per candidate, for its analyzer deadline.
    let mut durations = Vec::new();
    let mut cached = 0;
    {
        let mut query = connection.prepare(&format!(
            "SELECT f.path,f.size,f.modified_ns,EXISTS (SELECT 1 FROM audio_analysis a
                WHERE a.path=f.path AND a.size=f.size AND a.modified_ns=f.modified_ns AND a.engine_key=?1
                AND {FINAL}),
                CAST(f.frames AS REAL)/nullif(f.sample_rate,0)
             FROM files f ORDER BY f.path"
        ))?;
        for row in query.query_map(params![engine.key, legacy_timeout()], |r| {
            Ok((
                r.get::<_, String>(0)?,
                r.get::<_, i64>(1)?,
                r.get::<_, i64>(2)?,
                r.get::<_, bool>(3)?,
                r.get::<_, Option<f64>>(4)?,
            ))
        })? {
            let (path, size, modified, valid, seconds) = row?;
            crate::analysis_control::checkpoint()?;
            if valid {
                cached += 1;
            } else if eligible(&path) && Path::new(&path).is_file() {
                // Without a decoded length (e.g. compressed formats), assume ~128 kbit/s: a long estimate.
                durations.push(seconds.unwrap_or(size as f64 / 16_000.));
                candidates.push((path, size, modified));
            }
        }
    }
    let jobs = crate::analyzer_process::jobs();
    // About 16 files per worker keeps process start-up small without risking large repeats.
    let batch_size = (jobs * 16).clamp(BATCH, 4 * BATCH);
    let mut done = 0;
    if candidates.is_empty() {
        writeln!(out, "PROGRESS\tCACHED\tAUDIO\t{cached}")?;
        out.flush()?;
        return Ok(());
    }
    progress(out, done, candidates.len(), cached)?;
    for (batch, seconds) in candidates
        .chunks(batch_size)
        .zip(durations.chunks(batch_size))
    {
        crate::analysis_control::checkpoint()?;
        let scratch = tempfile::tempdir()?;
        let deadline = crate::analyzer_process::limit(
            crate::analyzer_process::BATCH_LIMIT,
            batch.len(),
            seconds.iter().sum(),
            jobs,
        );
        let (outcome, data) = run_job(&engine, batch, scratch.path(), "batch", jobs, deadline)?;
        let returned: BTreeSet<_> = data
            .iter()
            .filter_map(|d| d["filename"].as_str().map(path_key))
            .collect();
        if outcome.success() && returned.len() != batch.len() {
            return Err("Standalone analyzer analysis returned an incomplete batch".into());
        }
        // Validate and commit even a timed-out batch's completed rows before retrying gaps.
        done += store_results(connection, &engine, batch, data)?;
        progress(out, done, candidates.len(), cached)?;
        if let Some(reason) = outcome.stopped {
            return Err(reason.into());
        }
        crate::analysis_control::checkpoint()?;
        if !outcome.success() {
            eprintln!(
                "Analyzer batch {}: {}; retrying unfinished files individually",
                if outcome.timed_out() {
                    format!("exceeded {} seconds", deadline.as_secs())
                } else {
                    "failed".into()
                },
                outcome.diagnostics
            );
        }
        for (i, candidate) in batch
            .iter()
            .enumerate()
            .filter(|(_, r)| !returned.contains(&path_key(&r.0)))
        {
            crate::analysis_control::checkpoint()?;
            let single = std::slice::from_ref(candidate);
            let file_deadline = crate::analyzer_process::limit(
                crate::analyzer_process::FILE_LIMIT,
                1,
                seconds[i],
                1,
            );
            let (attempt, mut data) = run_job(
                &engine,
                single,
                scratch.path(),
                &format!("retry-{i}"),
                1,
                file_deadline,
            )?;
            if attempt.success() && data.is_empty() {
                return Err("Standalone analyzer omitted a retried file".into());
            }
            if data.is_empty() {
                if let Some(reason) = attempt.stopped {
                    return Err(reason.into());
                }
                let reason = if attempt.timed_out() {
                    crate::analyzer_process::TIMEOUT_STATUS
                } else {
                    "error: analyzer process failed"
                };
                eprintln!("{reason} ({} s): {}", file_deadline.as_secs(), candidate.0);
                data.push(serde_json::json!({"filename":candidate.0,"status":reason}));
            }
            done += store_results(connection, &engine, single, data)?;
            progress(out, done, candidates.len(), cached)?;
            if let Some(reason) = attempt.stopped {
                return Err(reason.into());
            }
        }
    }
    connection.execute("DELETE FROM audio_analysis WHERE NOT EXISTS (SELECT 1 FROM files f WHERE f.path=audio_analysis.path)",[])?;
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn completed_results_survive_a_later_failure_and_failed_audio_is_cached() {
        let temporary = tempfile::tempdir().unwrap();
        let mut db = crate::index::open(&temporary.path().join("index.sqlite")).unwrap();
        let mut batch = Vec::new();
        for i in 0..2 {
            let file = temporary.path().join(format!("{i}.wav"));
            fs::write(&file, b"fixture").unwrap();
            let stamp = fs::metadata(&file).unwrap();
            let modified = stamp
                .modified()
                .unwrap()
                .duration_since(UNIX_EPOCH)
                .unwrap()
                .as_nanos() as i64;
            let path = file.to_str().unwrap().to_owned();
            db.execute(
                "INSERT INTO files(path,size,modified_ns) VALUES(?1,?2,?3)",
                params![path, stamp.len() as i64, modified],
            )
            .unwrap();
            batch.push((path, stamp.len() as i64, modified));
        }
        let engine = Engine {
            executable: PathBuf::new(),
            key: "fixture-engine".into(),
        };
        let mut good = example();
        good["filename"] = Value::from(batch[0].0.clone());
        good["file_sample_rate_R"] = Value::from(44100);
        good["file_channel_count_R"] = Value::from(1);
        assert_eq!(
            store_results(&mut db, &engine, &batch, vec![good]).unwrap(),
            1
        );
        let mut bad = example();
        bad["filename"] = Value::from(batch[1].0.clone());
        bad["spectrum_features_VR"] = serde_json::json!([0.]);
        assert!(store_results(&mut db, &engine, &batch, vec![bad]).is_err());
        assert_eq!(
            db.query_row("SELECT count(*) FROM audio_analysis", [], |r| r
                .get::<_, usize>(0))
                .unwrap(),
            1
        );
        assert_eq!(pending(&db, &engine).unwrap(), 1);
        // A dev.43–dev.46 timeout had a fixed 15-second limit and is retried once.
        let legacy = serde_json::json!({"filename":batch[1].0,"status":crate::analyzer_process::LEGACY_TIMEOUT_STATUS});
        store_results(&mut db, &engine, &batch, vec![legacy]).unwrap();
        assert_eq!(pending(&db, &engine).unwrap(), 1);
        let failed = serde_json::json!({"filename":batch[1].0,"status":crate::analyzer_process::TIMEOUT_STATUS});
        store_results(&mut db, &engine, &batch, vec![failed]).unwrap();
        assert_eq!(pending(&db, &engine).unwrap(), 0);
        assert_eq!(
            db.query_row(
                "SELECT count(*) FROM audio_analysis WHERE category IS NULL",
                [],
                |r| r.get::<_, usize>(0)
            )
            .unwrap(),
            1
        );
        drop(db);
        let reopened = crate::index::open(&temporary.path().join("index.sqlite")).unwrap();
        assert_eq!(pending(&reopened, &engine).unwrap(), 0);
    }

    #[test]
    fn engine_revision_uses_content_not_install_location_or_timestamps() {
        let temporary = tempfile::tempdir().unwrap();
        let original = temporary.path().join("first install");
        let relocated = temporary.path().join("second install");
        let files = [
            "sample-clusters-analyzer.exe",
            "Models/OneShot-vs-Loops.model",
            "Models/OneShot-Categories.model",
        ];
        for folder in [&original, &relocated] {
            fs::create_dir_all(folder.join("Models")).unwrap();
            for name in files {
                fs::write(folder.join(name), name.as_bytes()).unwrap();
            }
        }
        let key = engine_for(original.join(files[0])).unwrap().key;
        assert_eq!(key, engine_for(relocated.join(files[0])).unwrap().key);
        for name in files {
            let file = relocated.join(name);
            let stamp = fs::FileTimes::new()
                .set_modified(UNIX_EPOCH + std::time::Duration::from_secs(123456));
            fs::OpenOptions::new()
                .write(true)
                .open(&file)
                .unwrap()
                .set_times(stamp)
                .unwrap();
        }
        assert_eq!(key, engine_for(relocated.join(files[0])).unwrap().key);
        for name in files {
            let file = relocated.join(name);
            let bytes = fs::read(&file).unwrap();
            let mut changed = bytes.clone();
            changed[0] ^= 1;
            let previous_stamp = fs::metadata(&file).unwrap().modified().unwrap();
            fs::write(&file, changed).unwrap();
            fs::OpenOptions::new()
                .write(true)
                .open(&file)
                .unwrap()
                .set_times(fs::FileTimes::new().set_modified(previous_stamp))
                .unwrap();
            assert_ne!(
                key,
                engine_for(relocated.join(files[0])).unwrap().key,
                "same-size, same-timestamp changes to {name} must invalidate results"
            );
            fs::write(&file, bytes).unwrap();
        }
        assert_eq!(key, engine_for(relocated.join(files[0])).unwrap().key);
    }

    fn example() -> Value {
        serde_json::json!({"status":"succeeded", "classes_VS":["OneShot"],
            "categories_VS":["Tone Pads & Textures"],
            "category_signature_VR":vec![0.0;29], "spectrum_features_VR":vec![0.0;5],
            "brightness_R":0.3,"harmonicity_R":0.8,"noisiness_R":0.2,
            "file_length_R":4.0,"base_note_R":62.0,"base_note_confidence_R":0.9})
    }

    #[test]
    fn validates_native_descriptors_and_keeps_audio_predictions() {
        let mut data = example();
        let prediction = super::prediction(&data).unwrap().unwrap();
        assert_eq!(
            (
                prediction.category,
                prediction.form,
                prediction.note,
                prediction.features.len()
            ),
            ("PAD", 1, 3, 152)
        );
        data["categories_VS"] = serde_json::json!(["An unknown future category"]);
        assert!(super::prediction(&data).is_err());
        data = example();
        data["spectrum_features_VR"] = serde_json::json!([1.0]);
        assert!(super::prediction(&data).is_err());
        data = example();
        data["status"] = serde_json::json!("error: cannot decode");
        assert!(super::prediction(&data).unwrap().is_none());
    }

    #[test]
    fn skips_actual_appledouble_but_accepts_audio_with_the_same_prefix() {
        let temp = tempfile::tempdir().unwrap();
        let sidecar = temp.path().join("._sample.wav");
        fs::write(&sidecar, [0, 5, 22, 7]).unwrap();
        assert!(!eligible(sidecar.to_str().unwrap()));
        fs::write(&sidecar, b"RIFF").unwrap();
        assert!(eligible(sidecar.to_str().unwrap()));
    }
}
