//! A conservative audio-only second pass for AFEC's uncategorized loops.
//! One-shot predictions on independent transients are evidence, not loop probabilities.
use crate::{audio, classifier};
use rusqlite::{Connection, params};
use serde_json::{Value, json};
use std::{collections::BTreeMap, fs, io::Write, path::Path, process::Command};

type Result<T> = std::result::Result<T, Box<dyn std::error::Error>>;
type Candidate = (String, i64, i64);
const REVISION: &str = "loop-signatures-v2";
pub const DECISION_REVISION: &str = "loop-consensus-v1";
const CATEGORY_IDS: [&str; 29] = [
    "OTHER",
    "BONGO",
    "CLAP",
    "CRASH",
    "RIDE",
    "HAT",
    "KICK",
    "METAL",
    "SNARE",
    "SNAP",
    "TOM",
    "GUIRO",
    "SCRATCH",
    "WOOD",
    "ZAP",
    "BASS",
    "HIGH_KEY",
    "LEAD",
    "PAD",
    "STAB",
    "BELL",
    "VOICE",
    "BREAK",
    "CRACK",
    "EXPLOSION",
    "NATURE",
    "NOISE",
    "SWEEP",
    "WHOOSH",
];
const BATCH: usize = 32;

pub fn schema(db: &Connection) -> rusqlite::Result<()> {
    db.execute_batch(
        "CREATE TABLE IF NOT EXISTS loop_analysis (
        path TEXT PRIMARY KEY NOT NULL, size INTEGER NOT NULL, modified_ns INTEGER NOT NULL,
        engine_key TEXT NOT NULL, revision TEXT NOT NULL, category TEXT,
        evidence TEXT NOT NULL
    ) WITHOUT ROWID;",
    )?;
    db.execute_batch(
        "CREATE TABLE IF NOT EXISTS loop_decisions (
        path TEXT PRIMARY KEY NOT NULL, size INTEGER NOT NULL, modified_ns INTEGER NOT NULL,
        engine_key TEXT NOT NULL, extraction_revision TEXT NOT NULL,
        decision_revision TEXT NOT NULL, category TEXT
    ) WITHOUT ROWID;",
    )
}

fn inventory(
    db: &Connection,
    engine: &classifier::Engine,
) -> rusqlite::Result<(Vec<Candidate>, usize)> {
    let mut query=db.prepare("SELECT f.path,f.size,f.modified_ns,
        EXISTS (SELECT 1 FROM loop_analysis l WHERE l.path=f.path AND l.size=f.size
            AND l.modified_ns=f.modified_ns AND l.engine_key=?1
            AND (l.revision=?2 OR (l.revision='transients-v1' AND l.category='DRUMS')))
        FROM files f JOIN audio_analysis a ON a.path=f.path AND a.size=f.size AND a.modified_ns=f.modified_ns
        WHERE a.engine_key=?1 AND a.form=2 AND a.category='OTHER' ORDER BY f.path")?;
    let mut rows = query.query(params![engine.key, REVISION])?;
    let mut work = Vec::new();
    let mut cached = 0;
    while let Some(row) = rows.next()? {
        let path: String = row.get(0)?;
        if row.get::<_, bool>(3)? {
            cached += 1;
        } else if Path::new(&path).is_file() {
            work.push((path, row.get(1)?, row.get(2)?));
        }
    }
    Ok((work, cached))
}

pub fn pending(db: &Connection, engine: &classifier::Engine) -> rusqlite::Result<usize> {
    Ok(inventory(db, engine)?.0.len() + pending_decisions(db, engine)?)
}

fn pending_decisions(db: &Connection, engine: &classifier::Engine) -> rusqlite::Result<usize> {
    db.query_row("SELECT count(*) FROM loop_analysis l
        JOIN files f ON f.path=l.path AND f.size=l.size AND f.modified_ns=l.modified_ns
        JOIN audio_analysis a ON a.path=f.path AND a.size=f.size AND a.modified_ns=f.modified_ns
        WHERE l.engine_key=?1 AND a.engine_key=?1 AND a.form=2 AND a.category='OTHER' AND l.revision=?2
        AND NOT EXISTS (SELECT 1 FROM loop_decisions d WHERE d.path=l.path AND d.size=l.size
            AND d.modified_ns=l.modified_ns AND d.engine_key=l.engine_key
            AND d.extraction_revision=l.revision AND d.decision_revision=?3)",
        params![engine.key,REVISION,DECISION_REVISION], |row| row.get(0))
}

struct Excerpt<'a> {
    offset: usize,
    samples: &'a [f32],
    kind: &'static str,
}

/// Up to eight strong, separated rises in the energy envelope, in the first 12 s.
fn transients(samples: &[f32], rate: u32) -> Vec<Excerpt<'_>> {
    let hop = (rate as usize / 200).max(1);
    let energy: Vec<f32> = samples
        .chunks_exact(hop)
        .map(|a| (a.iter().map(|x| x * x).sum::<f32>() / a.len() as f32).sqrt())
        .collect();
    let flux: Vec<f32> = energy
        .iter()
        .enumerate()
        .map(|(i, e)| (e - i.checked_sub(1).map(|j| energy[j]).unwrap_or(0.)).max(0.))
        .collect();
    let peak = flux.iter().copied().fold(0., f32::max);
    if peak < 0.0001 {
        return Vec::new();
    }
    let mut order: Vec<usize> = (0..flux.len()).collect();
    order.sort_by(|&a, &b| flux[b].total_cmp(&flux[a]).then(a.cmp(&b)));
    let mut selected: Vec<usize> = Vec::new();
    for i in order {
        if flux[i] < peak * 0.12 {
            break;
        }
        if selected.iter().any(|&j| i.abs_diff(j) <= 24) {
            continue;
        }
        let start = (i * hop).saturating_sub(rate as usize / 200);
        let end = (start + rate as usize * 18 / 100).min(samples.len());
        if end - start < rate as usize / 10 {
            continue;
        }
        selected.push(i);
        if selected.len() == 8 {
            break;
        }
    }
    selected.sort_unstable();
    selected
        .into_iter()
        .map(|i| {
            let start = (i * hop).saturating_sub(rate as usize / 200);
            Excerpt {
                offset: start,
                samples: &samples[start..(start + rate as usize * 18 / 100).min(samples.len())],
                kind: "transient",
            }
        })
        .collect()
}

fn excerpts(samples: &[f32], rate: u32) -> Vec<Excerpt<'_>> {
    let attacks = transients(samples, rate);
    if attacks.len() >= 4 {
        return attacks;
    }
    // Slow or sustained phrases still need representative, independent timbral evidence.
    let quarter = samples.len() / 4;
    let length = quarter.min(rate as usize / 2);
    if length < rate as usize / 10 {
        return Vec::new();
    }
    (0..4)
        .map(|i| {
            let start = i * quarter + (quarter - length) / 2;
            Excerpt {
                offset: start,
                samples: &samples[start..start + length],
                kind: "context",
            }
        })
        .collect()
}

fn write_wave(path: &Path, samples: &[f32], rate: u32) -> Result<()> {
    let size = (samples.len() * 2) as u32;
    let mut file = fs::File::create(path)?;
    file.write_all(b"RIFF")?;
    file.write_all(&(36 + size).to_le_bytes())?;
    file.write_all(b"WAVEfmt ")?;
    file.write_all(&16u32.to_le_bytes())?;
    file.write_all(&1u16.to_le_bytes())?;
    file.write_all(&1u16.to_le_bytes())?;
    file.write_all(&rate.to_le_bytes())?;
    file.write_all(&(rate * 2).to_le_bytes())?;
    file.write_all(&2u16.to_le_bytes())?;
    file.write_all(&16u16.to_le_bytes())?;
    file.write_all(b"data")?;
    file.write_all(&size.to_le_bytes())?;
    for sample in samples {
        file.write_all(&((sample.clamp(-1., 1.) * 32767.) as i16).to_le_bytes())?;
    }
    Ok(())
}

/// Model class order is the pinned AFEC 29-class contract. Exclude scratches and zaps.
fn signature(data: &Value) -> Option<Vec<f64>> {
    if data["status"].as_str()? != "succeeded" {
        return None;
    }
    let weights = data["category_signature_VR"].as_array()?;
    if weights.len() != 29 {
        return None;
    }
    let values: Vec<f64> = weights
        .iter()
        .map(|v| v.as_f64().filter(|n| n.is_finite() && *n >= 0.))
        .collect::<Option<_>>()?;
    let sum: f64 = values.iter().sum();
    if !sum.is_finite() || sum <= 0. {
        return None;
    }
    Some(values)
}

#[cfg(test)]
fn evidence(data: &Value) -> Option<[f64; 3]> {
    signature(data).map(|values| aggregate(&values))
}

fn aggregate(values: &[f64]) -> [f64; 3] {
    let sum: f64 = values.iter().sum();
    let drums = values[1..12].iter().sum::<f64>() + values[13];
    let tonal = values[15..22].iter().sum::<f64>();
    [drums / sum, tonal / sum, values[0] / sum]
}

fn classify(events: &[[f64; 3]]) -> Option<&'static str> {
    if events.len() < 4 {
        return None;
    }
    let count = events.len() as f64;
    let strong = events
        .iter()
        .filter(|e| e[0] >= 0.65 && e[1] <= 0.20 && e[2] <= 0.25)
        .count();
    let mean = |i: usize| events.iter().map(|e| e[i]).sum::<f64>() / count;
    // Both agreement and average evidence must hold; tonal/mixed content can veto.
    (strong as f64 / count >= 0.75 && mean(0) >= 0.70 && mean(1) <= 0.15 && mean(2) <= 0.20)
        .then_some("DRUMS")
}

/// A decision over retained evidence. Changing these gates never changes REVISION.
fn classify_saved(data: &Value) -> Option<&'static str> {
    if !data["error"].is_null() {
        return None;
    }
    let labels = data["category_ids"].as_array()?;
    if labels.len() != 29
        || labels
            .iter()
            .zip(CATEGORY_IDS)
            .any(|(a, b)| a.as_str() != Some(b))
    {
        return None;
    }
    let signatures = data["signatures"].as_array()?;
    if signatures.len() < 4 || data["expected"].as_u64()? != signatures.len() as u64 {
        return None;
    }
    let mut normalized = Vec::new();
    let mut aggregates = Vec::new();
    for row in signatures {
        let weights = row.as_array()?;
        if weights.len() != 29 {
            return None;
        }
        let values: Vec<f64> = weights
            .iter()
            .map(|n| n.as_f64().filter(|v| v.is_finite() && *v >= 0.))
            .collect::<Option<_>>()?;
        let sum: f64 = values.iter().sum();
        if !sum.is_finite() || sum <= 0. {
            return None;
        }
        aggregates.push(aggregate(&values));
        normalized.push(values.into_iter().map(|v| v / sum).collect::<Vec<_>>());
    }
    if let Some(drums) = classify(&aggregates) {
        return Some(drums);
    }
    let count = normalized.len() as f64;
    let mean: Vec<f64> = (0..29)
        .map(|i| normalized.iter().map(|row| row[i]).sum::<f64>() / count)
        .collect();
    let best = (1..29).max_by(|&a, &b| mean[a].total_cmp(&mean[b]))?;
    let minimum = if best >= 22 { 0.75 } else { 0.65 };
    let runner_up = mean
        .iter()
        .enumerate()
        .filter(|(i, _)| *i != best)
        .map(|(_, v)| *v)
        .fold(0., f64::max);
    let strong = normalized
        .iter()
        .filter(|row| {
            let alternative = row
                .iter()
                .enumerate()
                .filter(|(i, _)| *i != best)
                .map(|(_, v)| *v)
                .fold(0., f64::max);
            row[best] >= 0.55 && row[best] >= alternative + 0.20 && row[0] <= 0.25
        })
        .count();
    // None stays in normalization. A dominant instrument must agree across independent excerpts.
    if mean[best] < minimum || runner_up > 0.20 || mean[0] > 0.20 || strong as f64 / count < 0.75 {
        return None;
    }
    if best >= 15 && aggregates.iter().map(|a| a[0]).sum::<f64>() / count > 0.25 {
        return None;
    }
    Some(CATEGORY_IDS[best])
}

fn store_decision(
    db: &Connection,
    path: &str,
    size: i64,
    modified: i64,
    engine: &str,
    category: Option<&str>,
) -> rusqlite::Result<()> {
    db.execute("INSERT INTO loop_decisions(path,size,modified_ns,engine_key,extraction_revision,decision_revision,category)
        VALUES(?1,?2,?3,?4,?5,?6,?7) ON CONFLICT(path) DO UPDATE SET size=excluded.size,
        modified_ns=excluded.modified_ns,engine_key=excluded.engine_key,extraction_revision=excluded.extraction_revision,
        decision_revision=excluded.decision_revision,category=excluded.category",
        params![path,size,modified,engine,REVISION,DECISION_REVISION,category])?;
    Ok(())
}

fn refresh_decisions(
    db: &mut Connection,
    engine: &classifier::Engine,
    out: &mut impl Write,
) -> Result<()> {
    let mut done = 0;
    loop {
        crate::analysis_control::checkpoint()?;
        let batch: Vec<(String, i64, i64, String)> = {
            let mut query=db.prepare("SELECT l.path,l.size,l.modified_ns,l.evidence FROM loop_analysis l
                JOIN files f ON f.path=l.path AND f.size=l.size AND f.modified_ns=l.modified_ns
                JOIN audio_analysis a ON a.path=f.path AND a.size=f.size AND a.modified_ns=f.modified_ns
                WHERE l.engine_key=?1 AND a.engine_key=?1 AND a.form=2 AND a.category='OTHER' AND l.revision=?2
                AND NOT EXISTS (SELECT 1 FROM loop_decisions d WHERE d.path=l.path AND d.size=l.size
                    AND d.modified_ns=l.modified_ns AND d.engine_key=l.engine_key
                    AND d.extraction_revision=l.revision AND d.decision_revision=?3) ORDER BY l.path LIMIT 64")?;
            query
                .query_map(params![engine.key, REVISION, DECISION_REVISION], |r| {
                    Ok((r.get(0)?, r.get(1)?, r.get(2)?, r.get(3)?))
                })?
                .collect::<rusqlite::Result<_>>()?
        };
        if batch.is_empty() {
            break;
        }
        let tx = db.transaction()?;
        for (path, size, modified, payload) in &batch {
            let data: Value = serde_json::from_str(payload)?;
            store_decision(
                &tx,
                path,
                *size,
                *modified,
                &engine.key,
                classify_saved(&data),
            )?;
        }
        tx.commit()?;
        done += batch.len();
        writeln!(out, "PROGRESS\tRECLASSIFY\t{done}")?;
        out.flush()?;
    }
    Ok(())
}

pub fn analyze(db: &mut Connection, out: &mut impl Write) -> Result<()> {
    let Some(engine) = classifier::engine()? else {
        return Ok(());
    };
    refresh_decisions(db, &engine, out)?;
    let (work, cached) = inventory(db, &engine)?;
    if work.is_empty() {
        writeln!(out, "PROGRESS\tCACHED\tLOOPS\t{cached}")?;
        out.flush()?;
        return Ok(());
    }
    writeln!(out, "PROGRESS\tNATIVE\t0\t{}\tLOOPS\t{cached}", work.len())?;
    out.flush()?;
    let mut done = 0;
    for batch in work.chunks(BATCH) {
        crate::analysis_control::checkpoint()?;
        let scratch = tempfile::tempdir()?;
        let input = scratch.path().join("paths.txt");
        let output = scratch.path().join("events.sqlite");
        let mut paths = fs::File::create(&input)?;
        let mut requested = BTreeMap::new();
        let mut events = vec![Vec::new(); batch.len()];
        let mut signatures = vec![Vec::new(); batch.len()];
        let mut excerpt_metadata = vec![Vec::new(); batch.len()];
        let mut errors = vec![None; batch.len()];
        let mut expected = vec![0; batch.len()];
        for (i, (path, _, _)) in batch.iter().enumerate() {
            crate::analysis_control::checkpoint()?;
            let decoded = audio::prefix(Path::new(path));
            crate::analysis_control::checkpoint()?;
            match decoded {
                Ok((rate, mono)) => {
                    for (j, excerpt) in excerpts(&mono, rate).iter().enumerate() {
                        let name = format!("{i:02}-{j:02}.wav");
                        let file = scratch.path().join(&name);
                        write_wave(&file, excerpt.samples, rate)?;
                        writeln!(paths, "{}", file.display())?;
                        requested.insert(
                            name,
                            (
                                i,
                                excerpt.offset as f64 / rate as f64,
                                excerpt.samples.len() as f64 / rate as f64,
                                excerpt.kind,
                            ),
                        );
                        expected[i] += 1;
                    }
                }
                Err(error) => errors[i] = Some(format!("Transient decode unavailable: {error}")),
            }
        }
        drop(paths);
        let mut stopped = None;
        if !requested.is_empty() {
            let jobs = crate::analyzer_process::jobs();
            let deadline = crate::analyzer_process::limit(
                crate::analyzer_process::BATCH_LIMIT,
                requested.len(),
                requested.values().map(|excerpt| excerpt.2).sum(),
                jobs,
            );
            let mut command = Command::new(&engine.executable);
            command
                .args(["--level", "high", "--jobs", &jobs.to_string(), "--out"])
                .arg(&output)
                .arg("--paths-file")
                .arg(&input);
            let result = crate::analyzer_process::run(&mut command, deadline)?;
            stopped = result.stopped;
            let descriptors = if output.exists() {
                match classifier::read_descriptors(&output) {
                    Ok(data) => data,
                    Err(_) if !result.success() => Vec::new(),
                    Err(error) => return Err(error),
                }
            } else {
                Vec::new()
            };
            for data in descriptors {
                let name = data["filename"]
                    .as_str()
                    .and_then(|v| Path::new(v).file_name())
                    .and_then(|v| v.to_str())
                    .ok_or("Missing loop transient identity")?;
                let (i, offset, seconds, kind) = requested
                    .remove(name)
                    .ok_or("Unexpected or duplicate loop transient")?;
                if let Some(weights) = signature(&data) {
                    events[i].push(aggregate(&weights));
                    signatures[i].push(weights);
                    let mut descriptor =
                        json!({"offset_seconds":offset,"duration_seconds":seconds,"kind":kind});
                    for key in [
                        "base_note_R",
                        "base_note_confidence_R",
                        "pitch_confidence_R",
                        "harmonicity_R",
                        "brightness_R",
                        "noisiness_R",
                    ] {
                        if let Some(number) = data[key].as_f64().filter(|n| n.is_finite()) {
                            descriptor[key] = json!(number);
                        }
                    }
                    if let Some(types) = data["class_signature_VR"].as_array()
                        && types.len() == 2
                        && types.iter().all(|n| n.as_f64().is_some_and(f64::is_finite))
                    {
                        descriptor["class_signature"] = json!(types);
                    }
                    excerpt_metadata[i].push(descriptor);
                } else {
                    errors[i] = Some("Transient analysis unavailable".into());
                }
            }
            if !requested.is_empty() {
                if result.success() {
                    return Err("Missing loop transient results".into());
                }
                if stopped.is_none() {
                    let reason = if result.timed_out() {
                        "Transient analysis exceeded its time limit"
                    } else {
                        "Transient analyzer process failed"
                    };
                    for &(i, _, _, _) in requested.values() {
                        errors[i] = Some(reason.into());
                    }
                    eprintln!("{reason}: {}", result.diagnostics);
                }
            }
        }
        // Commit bounded batches so stopping a large library pass keeps completed work.
        let tx = db.transaction()?;
        let mut saved = 0;
        for (i, (path, size, modified)) in batch.iter().enumerate() {
            // A pause is not a negative classification. Incomplete originals remain pending.
            if stopped.is_some() && errors[i].is_none() && events[i].len() != expected[i] {
                continue;
            }
            let meta = fs::metadata(path)?;
            let now = i64::try_from(
                meta.modified()?
                    .duration_since(std::time::UNIX_EPOCH)?
                    .as_nanos(),
            )?;
            if meta.len() != *size as u64 || now != *modified {
                return Err("Audio changed during loop analysis; retry Rescan".into());
            }
            let detail = json!({"revision":REVISION,"category_ids":CATEGORY_IDS,
                "signatures":signatures[i],"descriptors":excerpt_metadata[i],"events":events[i],
                "expected":expected[i],"error":errors[i]});
            let category = classify_saved(&detail);
            tx.execute("INSERT INTO loop_analysis(path,size,modified_ns,engine_key,revision,category,evidence)
                VALUES(?1,?2,?3,?4,?5,?6,?7) ON CONFLICT(path) DO UPDATE SET size=excluded.size,
                modified_ns=excluded.modified_ns,engine_key=excluded.engine_key,revision=excluded.revision,
                category=excluded.category,evidence=excluded.evidence",
                params![path,size,modified,engine.key,REVISION,category,detail.to_string()])?;
            store_decision(&tx, path, *size, *modified, &engine.key, category)?;
            saved += 1;
        }
        tx.commit()?;
        done += saved;
        writeln!(
            out,
            "PROGRESS\tNATIVE\t{}\t{}\tLOOPS\t{cached}",
            done,
            work.len()
        )?;
        out.flush()?;
        if let Some(reason) = stopped {
            return Err(reason.into());
        }
        crate::analysis_control::checkpoint()?;
    }
    Ok(())
}

pub const VALID_REVISION: &str = REVISION;

/// Recover a strong full-file Bass prediction suppressed by AFEC's Loop gate.
/// Unlike transient classification this is a cheap cache projection, so changes
/// to its decision gates must not invalidate the expensive transient cache.
pub fn cached_bass(data: &Value) -> Option<&'static str> {
    if data["status"].as_str()? != "succeeded"
        || data["classes_VS"].as_array()?.first()?.as_str()? != "Loop"
    {
        return None;
    }
    let scores = data["category_signature_VR"].as_array()?;
    if scores.len() != 29 {
        return None;
    }
    let weights: Vec<f64> = scores
        .iter()
        .map(|value| value.as_f64().filter(|n| n.is_finite() && *n >= 0.))
        .collect::<Option<_>>()?;
    let total: f64 = weights.iter().sum();
    let bass = weights[15];
    let register = data["base_note_R"].as_f64()?;
    let periodicity = data["pitch_confidence_R"].as_f64()?;
    let harmonicity = data["harmonicity_R"].as_f64()?;
    // Keep None in the denominator: tiny residual bass scores are not evidence.
    // Periodicity supports moving bass lines even when one fixed note is uncertain.
    (total.is_finite()
        && total > 0.
        && bass / total >= 0.65
        && (20.0..=52.0).contains(&register)
        && periodicity.is_finite()
        && periodicity >= 0.65
        && harmonicity.is_finite()
        && harmonicity >= 0.55)
        .then_some("BASS")
}

#[cfg(test)]
mod tests {
    use super::*;

    fn saved(rows: Vec<Vec<f64>>) -> Value {
        json!({"category_ids":CATEGORY_IDS,"expected":rows.len(),"signatures":rows,"error":null})
    }
    fn single(index: usize) -> Vec<f64> {
        let mut row = vec![0.; 29];
        row[index] = 1.;
        row
    }

    #[test]
    fn full_scores_support_multiple_roles_and_reject_mixtures_without_changing_audio_revision() {
        for index in [15, 16, 17, 18, 19, 20, 21, 22, 25, 26, 27, 28] {
            assert_eq!(
                classify_saved(&saved(vec![single(index); 8])),
                Some(CATEGORY_IDS[index])
            );
        }
        assert_eq!(classify_saved(&saved(vec![single(6); 8])), Some("DRUMS"));
        assert_eq!(classify_saved(&saved(vec![single(0); 8])), None);
        assert_eq!(classify_saved(&saved(vec![single(15); 3])), None);
        let mut mixed = vec![single(15); 4];
        mixed.extend(vec![single(18); 4]);
        assert_eq!(classify_saved(&saved(mixed)), None);
        let mut invalid = saved(vec![single(17); 8]);
        invalid["signatures"][0][0] = Value::Null;
        assert_eq!(classify_saved(&invalid), None);
        let mut reordered = saved(vec![single(17); 8]);
        reordered["category_ids"][0] = json!("BASS");
        assert_eq!(classify_saved(&reordered), None);
        let mut incomplete = saved(vec![single(17); 8]);
        incomplete["expected"] = json!(9);
        assert_eq!(classify_saved(&incomplete), None);
        let mut failed = saved(vec![single(17); 8]);
        failed["error"] = json!("interrupted");
        assert_eq!(classify_saved(&failed), None);
    }

    #[test]
    fn sustained_phrases_use_nonoverlapping_context_windows() {
        let pcm = vec![0.4; 32_000 * 12];
        let segments = excerpts(&pcm, 32_000);
        assert_eq!(segments.len(), 4);
        assert!(
            segments
                .iter()
                .all(|e| e.kind == "context" && e.samples.len() == 16_000)
        );
        assert!(
            segments
                .windows(2)
                .all(|pair| pair[0].offset + pair[0].samples.len() <= pair[1].offset)
        );
        assert!(excerpts(&[0.; 1600], 32_000).is_empty());
    }

    #[test]
    fn bass_projection_requires_model_evidence_and_low_harmonic_pitch() {
        let mut weights = vec![0.; 29];
        weights[0] = 0.1;
        weights[15] = 0.9;
        let good = json!({"status":"succeeded","classes_VS":["Loop"],
            "category_signature_VR":weights,"base_note_R":38.,
            "pitch_confidence_R":0.85,"harmonicity_R":0.74,
            "base_note_confidence_R":0.0,"filename":"Snare Pad F# Major.wav"});
        assert_eq!(cached_bass(&good), Some("BASS"));
        for (field, value) in [
            ("base_note_R", json!(64.)),
            ("pitch_confidence_R", json!(0.3)),
            ("harmonicity_R", json!(0.2)),
            ("classes_VS", json!(["OneShot"])),
            ("pitch_confidence_R", Value::Null),
        ] {
            let mut bad = good.clone();
            bad[field] = value;
            assert_eq!(cached_bass(&bad), None, "{field}");
        }
        let mut unknown = good.clone();
        unknown["category_signature_VR"][0] = json!(0.99);
        unknown["category_signature_VR"][15] = json!(0.01);
        assert_eq!(cached_bass(&unknown), None, "None must not be discarded");
        let mut invalid = good.clone();
        invalid["category_signature_VR"][0] = json!(-1.);
        assert_eq!(cached_bass(&invalid), None);
        let mut renamed = good.clone();
        renamed["filename"] = json!("Upright Bass.wav");
        assert_eq!(cached_bass(&renamed), cached_bass(&good));
        // AFEC weights are normalized relative strengths, not absolute probabilities.
        let mut scaled = good.clone();
        scaled["category_signature_VR"][0] = json!(0.001);
        scaled["category_signature_VR"][15] = json!(0.009);
        assert_eq!(cached_bass(&scaled), Some("BASS"));
    }

    #[test]
    fn consensus_rejects_tonal_mixed_unknown_and_sparse_evidence() {
        assert_eq!(classify(&[[0.95, 0.02, 0.01]; 8]), Some("DRUMS"));
        for events in [
            vec![[0.1, 0.85, 0.01]; 8],
            vec![[0.55, 0.4, 0.01]; 8],
            vec![[0.01, 0.01, 0.97]; 8],
            vec![[0.95, 0.02, 0.01]; 3],
        ] {
            assert_eq!(classify(&events), None);
        }
        let mut events = vec![[0.95, 0.02, 0.01]; 4];
        events.extend([[0.1, 0.85, 0.01]; 4]);
        assert_eq!(classify(&events), None);
    }

    #[test]
    fn onset_selection_is_bounded_and_silence_supplies_no_evidence() {
        assert!(transients(&vec![0.; 32000], 32000).is_empty());
        let mut pcm = vec![0.; 32000 * 12];
        for i in (0..pcm.len()).step_by(8000) {
            pcm[i..i + 1600].fill(0.7);
        }
        let events = transients(&pcm, 32000);
        assert_eq!(events.len(), 8);
        assert!(events.iter().all(|e| e.samples.len() == 5760));
    }

    #[test]
    fn invalid_scores_and_non_drum_percussion_do_not_become_drums() {
        assert!(evidence(&json!({"status":"succeeded","category_signature_VR":[0.]})).is_none());
        for index in [0, 12, 14, 15, 28] {
            let mut scores = vec![0.; 29];
            scores[index] = 1.;
            let data = json!({"status":"succeeded","category_signature_VR":scores});
            assert_eq!(evidence(&data).unwrap()[0], 0.);
        }
    }
}
