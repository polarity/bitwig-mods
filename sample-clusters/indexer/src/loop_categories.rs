//! A conservative audio-only second pass for AFEC's uncategorized loops.
//! One-shot predictions on independent transients are evidence, not loop probabilities.
use crate::{audio, classifier};
use rusqlite::{Connection, params};
use serde_json::{Value, json};
use std::{
    collections::BTreeMap,
    fs,
    io::Write,
    path::Path,
    process::{Command, Stdio},
};

type Result<T> = std::result::Result<T, Box<dyn std::error::Error>>;
const REVISION: &str = "transients-v1";
const BATCH: usize = 32;

pub fn schema(db: &Connection) -> rusqlite::Result<()> {
    db.execute_batch(
        "CREATE TABLE IF NOT EXISTS loop_analysis (
        path TEXT PRIMARY KEY NOT NULL, size INTEGER NOT NULL, modified_ns INTEGER NOT NULL,
        engine_key TEXT NOT NULL, revision TEXT NOT NULL, category TEXT,
        evidence TEXT NOT NULL
    ) WITHOUT ROWID;",
    )
}

fn candidates(
    db: &Connection,
    engine: &classifier::Engine,
) -> rusqlite::Result<Vec<(String, i64, i64)>> {
    let mut query = db.prepare(
        "SELECT f.path,f.size,f.modified_ns FROM files f
        JOIN audio_analysis a ON a.path=f.path AND a.size=f.size AND a.modified_ns=f.modified_ns
        WHERE a.engine_key=?1 AND a.form=2 AND a.category='OTHER'
        AND NOT EXISTS (SELECT 1 FROM loop_analysis l WHERE l.path=f.path AND l.size=f.size
            AND l.modified_ns=f.modified_ns AND l.engine_key=?1 AND l.revision=?2)
        ORDER BY f.path",
    )?;
    query
        .query_map(params![engine.key, REVISION], |r| {
            Ok((r.get(0)?, r.get(1)?, r.get(2)?))
        })?
        .filter_map(|row| match row {
            Ok(row) if Path::new(&row.0).is_file() => Some(Ok(row)),
            Ok(_) => None,
            Err(error) => Some(Err(error)),
        })
        .collect()
}

pub fn pending(db: &Connection, engine: &classifier::Engine) -> rusqlite::Result<usize> {
    Ok(candidates(db, engine)?.len())
}

/// Up to eight strong, separated rises in the energy envelope, in the first 12 s.
fn transients(samples: &[f32], rate: u32) -> Vec<&[f32]> {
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
            &samples[start..(start + rate as usize * 18 / 100).min(samples.len())]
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
fn evidence(data: &Value) -> Option<[f64; 3]> {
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
    if sum <= 0. {
        return None;
    }
    let drums = values[1..12].iter().sum::<f64>() + values[13];
    let tonal = values[15..22].iter().sum::<f64>();
    Some([drums / sum, tonal / sum, values[0] / sum])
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

pub fn analyze(db: &mut Connection, out: &mut impl Write) -> Result<()> {
    let Some(engine) = classifier::engine()? else {
        return Ok(());
    };
    let work = candidates(db, &engine)?;
    if work.is_empty() {
        return Ok(());
    }
    writeln!(out, "PROGRESS\tNATIVE\t0\t{}", work.len())?;
    out.flush()?;
    for (number, batch) in work.chunks(BATCH).enumerate() {
        let scratch = tempfile::tempdir()?;
        let input = scratch.path().join("paths.txt");
        let output = scratch.path().join("events.sqlite");
        let mut paths = fs::File::create(&input)?;
        let mut requested = BTreeMap::new();
        let mut events = vec![Vec::new(); batch.len()];
        let mut errors = vec![None; batch.len()];
        let mut expected = vec![0; batch.len()];
        for (i, (path, _, _)) in batch.iter().enumerate() {
            match audio::prefix(Path::new(path)) {
                Ok((rate, mono)) => {
                    for (j, slice) in transients(&mono, rate).iter().enumerate() {
                        let name = format!("{i:02}-{j:02}.wav");
                        let file = scratch.path().join(&name);
                        write_wave(&file, slice, rate)?;
                        writeln!(paths, "{}", file.display())?;
                        requested.insert(name, i);
                        expected[i] += 1;
                    }
                }
                Err(error) => errors[i] = Some(format!("Transient decode unavailable: {error}")),
            }
        }
        drop(paths);
        if !requested.is_empty() {
            let mut command = Command::new(&engine.executable);
            command
                .args(["--level", "high", "--jobs", "2", "--out"])
                .arg(&output)
                .arg("--paths-file")
                .arg(&input)
                .stdout(Stdio::null());
            #[cfg(windows)]
            {
                use std::os::windows::process::CommandExt;
                command.creation_flags(0x08000000);
            }
            let result = command.output()?;
            if !result.status.success() {
                return Err(format!(
                    "Loop transient analyzer failed: {}",
                    String::from_utf8_lossy(&result.stderr)
                )
                .into());
            }
            for data in classifier::read_descriptors(&output)? {
                let name = data["filename"]
                    .as_str()
                    .and_then(|v| Path::new(v).file_name())
                    .and_then(|v| v.to_str())
                    .ok_or("Missing loop transient identity")?;
                let i = requested
                    .remove(name)
                    .ok_or("Unexpected or duplicate loop transient")?;
                if let Some(scores) = evidence(&data) {
                    events[i].push(scores);
                } else {
                    errors[i] = Some("Transient analysis unavailable".into());
                }
            }
            if !requested.is_empty() {
                return Err("Missing loop transient results".into());
            }
        }
        // Commit bounded batches so stopping a large library pass keeps completed work.
        let tx = db.transaction()?;
        for (i, (path, size, modified)) in batch.iter().enumerate() {
            let meta = fs::metadata(path)?;
            let now = i64::try_from(
                meta.modified()?
                    .duration_since(std::time::UNIX_EPOCH)?
                    .as_nanos(),
            )?;
            if meta.len() != *size as u64 || now != *modified {
                return Err("Audio changed during loop analysis; retry Rescan".into());
            }
            let category = if errors[i].is_none() && events[i].len() == expected[i] {
                classify(&events[i])
            } else {
                None
            };
            let detail = json!({"revision":REVISION,"events":events[i],"expected":expected[i],"error":errors[i]});
            tx.execute("INSERT INTO loop_analysis(path,size,modified_ns,engine_key,revision,category,evidence)
                VALUES(?1,?2,?3,?4,?5,?6,?7) ON CONFLICT(path) DO UPDATE SET size=excluded.size,
                modified_ns=excluded.modified_ns,engine_key=excluded.engine_key,revision=excluded.revision,
                category=excluded.category,evidence=excluded.evidence",
                params![path,size,modified,engine.key,REVISION,category,detail.to_string()])?;
        }
        tx.commit()?;
        writeln!(
            out,
            "PROGRESS\tNATIVE\t{}\t{}",
            ((number + 1) * BATCH).min(work.len()),
            work.len()
        )?;
        out.flush()?;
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
        assert!(events.iter().all(|e| e.len() == 5760));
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
