use crate::audio;
use crate::progress::Progress;
use rusqlite::{Connection, OptionalExtension, TransactionBehavior, params};
use std::collections::BTreeSet;
use std::fs::{self, File};
use std::io::{self, Write};
use std::path::{Path, PathBuf};
use std::time::{Duration, UNIX_EPOCH};
use walkdir::WalkDir;

type Result<T> = std::result::Result<T, Box<dyn std::error::Error>>;
const PAGE_SIZE: i64 = 96;

pub fn open(path: &Path) -> Result<Connection> {
    if let Some(parent) = path
        .parent()
        .filter(|parent| !parent.as_os_str().is_empty())
    {
        fs::create_dir_all(parent)?;
    }
    let mut connection = Connection::open(path)?;
    connection.busy_timeout(Duration::from_secs(5))?;
    connection.pragma_update(None, "foreign_keys", "ON")?;
    let schema =
        |db: &Connection| db.pragma_query_value(None, "user_version", |row| row.get::<_, i64>(0));
    let version = schema(&connection)?;
    if version < 4 {
        if version == 0 {
            connection.pragma_update(None, "journal_mode", "WAL")?;
        }
        let tx = connection.transaction_with_behavior(TransactionBehavior::Immediate)?;
        match schema(&tx)? {
            0 => tx.execute_batch(
                "CREATE TABLE IF NOT EXISTS roots (
                     id INTEGER PRIMARY KEY,
                     path TEXT NOT NULL UNIQUE,
                     available INTEGER NOT NULL DEFAULT 0
                 );
                 CREATE TABLE IF NOT EXISTS files (
                     path TEXT NOT NULL PRIMARY KEY,
                     size INTEGER NOT NULL,
                     modified_ns INTEGER NOT NULL,
                     frames INTEGER,
                     sample_rate INTEGER,
                     channels INTEGER,
                     error TEXT,
                     sound BLOB,
                     sample_form INTEGER,
                     tonal INTEGER
                 ) WITHOUT ROWID;
                 CREATE TABLE IF NOT EXISTS root_files (
                     root_id INTEGER NOT NULL REFERENCES roots(id) ON DELETE CASCADE,
                     path TEXT NOT NULL REFERENCES files(path),
                     PRIMARY KEY (root_id, path)
                 ) WITHOUT ROWID;
                 CREATE INDEX IF NOT EXISTS root_files_path ON root_files(path);
                 PRAGMA user_version = 4;",
            )?,
            1 => tx.execute_batch(
                "ALTER TABLE files ADD COLUMN sound BLOB;
                 ALTER TABLE files ADD COLUMN sample_form INTEGER;
                 ALTER TABLE files ADD COLUMN tonal INTEGER;
                 PRAGMA user_version = 4;",
            )?,
            2 => tx.execute_batch(
                "ALTER TABLE files ADD COLUMN sample_form INTEGER;
                 ALTER TABLE files ADD COLUMN tonal INTEGER;
                 PRAGMA user_version = 4;",
            )?,
            3 => tx.execute_batch(
                "ALTER TABLE files ADD COLUMN tonal INTEGER; PRAGMA user_version = 4;",
            )?,
            4 => {}
            version => return Err(format!("Unsupported sample index schema {version}").into()),
        }
        tx.commit()?;
    } else if version != 4 {
        return Err(format!("Unsupported sample index schema {version}").into());
    }
    connection.execute_batch(
        "CREATE TABLE IF NOT EXISTS category_feedback (
             path TEXT PRIMARY KEY NOT NULL,
             category TEXT NOT NULL,
             size INTEGER NOT NULL,
             modified_ns INTEGER NOT NULL
         ) WITHOUT ROWID;",
    )?;
    connection.execute_batch(
        "CREATE TABLE IF NOT EXISTS sample_feedback (
             path TEXT PRIMARY KEY NOT NULL,
             size INTEGER NOT NULL,
             modified_ns INTEGER NOT NULL,
             category TEXT,
             form TEXT,
             root TEXT,
             mode TEXT
         ) WITHOUT ROWID;",
    )?;
    crate::classifier::schema(&connection)?;
    crate::loop_categories::schema(&connection)?;
    crate::analysis_control::schema(&connection)?;
    Ok(connection)
}

pub fn record_category(connection: &Connection, path: &str, category: &str) -> Result<()> {
    if !crate::classifier::valid_category(category) {
        return Err("Invalid training category".into());
    }
    let updated = connection.execute(
        "INSERT INTO category_feedback (path, category, size, modified_ns)
            SELECT path, ?2, size, modified_ns FROM files WHERE path = ?1 AND frames IS NOT NULL
         ON CONFLICT(path) DO UPDATE SET category = excluded.category, size = excluded.size,
            modified_ns = excluded.modified_ns",
        params![path, category],
    )?;
    if updated == 0 {
        return Err("Sample audio is no longer indexed".into());
    }
    Ok(())
}

pub fn record_feedback(connection: &Connection, path: &str, values: &[String]) -> Result<()> {
    let [category, form, root, mode] = values else {
        return Err("Missing sample feedback fields".into());
    };
    if (!category.is_empty() && !crate::classifier::valid_category(category))
        || !matches!(form.as_str(), "" | "LOOP" | "ONE_SHOT" | "UNKNOWN")
        || (!root.is_empty()
            && !root
                .parse::<i8>()
                .is_ok_and(|note| (-1..12).contains(&note)))
        || !matches!(
            mode.as_str(),
            "" | "NONE"
                | "MAJOR"
                | "MINOR"
                | "DORIAN"
                | "PHRYGIAN"
                | "LYDIAN"
                | "MIXOLYDIAN"
                | "LOCRIAN"
        )
    {
        return Err("Invalid sample feedback".into());
    }
    let updated = connection.execute(
        "INSERT INTO sample_feedback (path, size, modified_ns, category, form, root, mode)
            SELECT path, size, modified_ns, ?2, ?3, ?4, ?5 FROM files WHERE path = ?1 AND frames IS NOT NULL
         ON CONFLICT(path) DO UPDATE SET size = excluded.size, modified_ns = excluded.modified_ns,
            category = excluded.category, form = excluded.form, root = excluded.root, mode = excluded.mode",
        params![path, category, form, root, mode],
    )?;
    if updated == 0 {
        return Err("Sample audio is no longer indexed".into());
    }
    Ok(())
}

fn roots(connection: &Connection) -> rusqlite::Result<Vec<(i64, String, bool)>> {
    connection
        .prepare("SELECT id, path, available FROM roots ORDER BY path")?
        .query_map([], |row| Ok((row.get(0)?, row.get(1)?, row.get(2)?)))?
        .collect()
}

fn canonical_folder(path: &Path) -> io::Result<PathBuf> {
    let canonical = path.canonicalize()?;
    if !canonical.is_dir() {
        return Err(io::Error::other("expected a directory"));
    }
    // Expose an ordinary drive or UNC path to Bitwig. Rust uses the extended form internally.
    #[cfg(windows)]
    if let Some(text) = canonical.to_str() {
        if let Some(unc) = text.strip_prefix(r"\\?\UNC\") {
            return Ok(PathBuf::from(format!(r"\\{unc}")));
        }
        if let Some(disk) = text.strip_prefix(r"\\?\")
            && disk.as_bytes().get(1) == Some(&b':')
        {
            return Ok(PathBuf::from(disk));
        }
    }
    Ok(canonical)
}

fn configure(connection: &Connection, selected: Vec<String>) -> Result<()> {
    let current = roots(connection)?;
    let mut keep = BTreeSet::new();
    for path in selected {
        if current.iter().any(|(_, existing, _)| *existing == path) {
            keep.insert(path);
            continue;
        }
        let canonical = canonical_folder(Path::new(&path))
            .map_err(|error| format!("Cannot add folder {path}: {error}"))?;
        keep.insert(
            canonical
                .into_os_string()
                .into_string()
                .map_err(|_| "Folder path is not representable as UTF-8")?,
        );
    }
    for (id, path, _) in current {
        if !keep.contains(&path) {
            connection.execute("DELETE FROM roots WHERE id = ?1", [id])?;
        }
    }
    let mut insert = connection.prepare("INSERT OR IGNORE INTO roots (path) VALUES (?1)")?;
    for path in keep {
        insert.execute([path])?;
    }
    Ok(())
}

#[derive(Default)]
pub struct Scan {
    pub read: usize,
    pub reused: usize,
    pub skipped: usize,
}

/// A resumed native phase must not trust stored revisions after files changed on disk.
/// Unchanged files retain every cached descriptor; discovery is needed only on a mismatch.
pub fn revisions_changed(connection: &Connection) -> Result<bool> {
    let mut query = connection.prepare("SELECT path,size,modified_ns FROM files ORDER BY path")?;
    let mut rows = query.query([])?;
    while let Some(row) = rows.next()? {
        crate::analysis_control::checkpoint()?;
        let path: String = row.get(0)?;
        let expected = (row.get::<_, i64>(1)?, row.get::<_, i64>(2)?);
        match fs::metadata(path).and_then(|metadata| stamp(&metadata)) {
            Ok(actual) if actual == expected => {}
            _ => return Ok(true),
        }
    }
    Ok(false)
}

// An I/O problem walking a folder makes its old membership safer than a partial listing.
#[derive(Debug)]
enum FolderError {
    Io(io::Error),
    Db(rusqlite::Error),
    Progress(io::Error),
}

impl From<io::Error> for FolderError {
    fn from(error: io::Error) -> Self {
        Self::Io(error)
    }
}

impl From<rusqlite::Error> for FolderError {
    fn from(error: rusqlite::Error) -> Self {
        Self::Db(error)
    }
}

fn stamp(metadata: &fs::Metadata) -> io::Result<(i64, i64)> {
    let modified = metadata.modified()?;
    let nanos = match modified.duration_since(UNIX_EPOCH) {
        Ok(duration) => duration.as_nanos() as i128,
        Err(before) => -(before.duration().as_nanos() as i128),
    };
    Ok((
        i64::try_from(metadata.len()).map_err(io::Error::other)?,
        i64::try_from(nanos).map_err(io::Error::other)?,
    ))
}

struct Candidate {
    path: PathBuf,
    stamp: (i64, i64),
    work: u64,
}

fn discover_folder(
    connection: &Connection,
    root: &str,
    progress: &mut Progress<'_>,
) -> std::result::Result<Vec<Candidate>, FolderError> {
    if !fs::metadata(root)?.is_dir() {
        return Err(io::Error::other("expected a directory").into());
    }
    let mut previous = connection.prepare(
        "SELECT size, modified_ns FROM files WHERE path = ?1
         AND ((sound IS NOT NULL AND sample_form IS NOT NULL AND tonal IS NOT NULL)
           OR EXISTS (SELECT 1 FROM audio_analysis a WHERE a.path=files.path AND a.size=files.size AND a.modified_ns=files.modified_ns AND a.features IS NOT NULL)
           OR (error IS NOT NULL AND error NOT IN (
             'malformed stream: wav: malformed fmt_pcm chunk',
             'malformed stream: wav: malformed fmt_ieee chunk')))",
    )?;
    let mut candidates = Vec::new();
    let native = crate::classifier::engine()
        .map_err(|error| io::Error::other(error.to_string()))?
        .is_some();
    for entry in WalkDir::new(root).min_depth(1).follow_links(false) {
        crate::analysis_control::checkpoint_io().map_err(FolderError::Progress)?;
        let entry = entry.map_err(io::Error::other)?;
        let path = entry.path();
        if !entry.file_type().is_file()
            || !(audio::supported(path) || native && crate::classifier::supported(path))
            || !crate::classifier::eligible(&path.to_string_lossy())
        {
            continue;
        }
        let stamp = stamp(&entry.metadata().map_err(io::Error::other)?)?;
        let old = match path.to_str() {
            Some(key) => previous
                .query_row([key], |r| Ok((r.get(0)?, r.get(1)?)))
                .optional()?,
            None => None,
        };
        // File checks have a fixed cost; files that need decoding also scale with their size.
        let work = if old == Some(stamp) {
            1
        } else {
            1 + stamp.0 as u64 / 65_536
        };
        candidates.push(Candidate {
            path: entry.into_path(),
            stamp,
            work,
        });
        progress.discovered().map_err(FolderError::Progress)?;
    }
    Ok(candidates)
}

fn scan_folder(
    connection: &Connection,
    id: i64,
    candidates: &[Candidate],
    reset_seen: bool,
    finish_membership: bool,
    mut before_file: impl FnMut(u64) -> io::Result<()>,
) -> std::result::Result<Scan, FolderError> {
    let mut stats = Scan::default();
    if reset_seen {
        connection.execute("DELETE FROM seen", [])?;
    }
    let mut previous = connection.prepare(
        "SELECT size, modified_ns, (sound IS NOT NULL AND sample_form IS NOT NULL AND tonal IS NOT NULL)
         OR EXISTS (SELECT 1 FROM audio_analysis a WHERE a.path=files.path AND a.size=files.size AND a.modified_ns=files.modified_ns AND a.features IS NOT NULL)
         OR (error IS NOT NULL AND error NOT IN (
             'malformed stream: wav: malformed fmt_pcm chunk',
             'malformed stream: wav: malformed fmt_ieee chunk'))
         FROM files WHERE path = ?1",
    )?;
    let mut remember = connection.prepare("INSERT OR IGNORE INTO seen VALUES (?1)")?;
    let mut link =
        connection.prepare("INSERT OR IGNORE INTO root_files(root_id,path) VALUES(?1,?2)")?;
    let mut store = connection.prepare(
        "INSERT INTO files (path, size, modified_ns, frames, sample_rate, channels, error, sound, sample_form, tonal)
         VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10)
         ON CONFLICT(path) DO UPDATE SET size=excluded.size, modified_ns=excluded.modified_ns,
           frames=excluded.frames, sample_rate=excluded.sample_rate,
           channels=excluded.channels, error=excluded.error, sound=excluded.sound,
           sample_form=excluded.sample_form, tonal=excluded.tonal",
    )?;
    for candidate in candidates {
        before_file(candidate.work).map_err(FolderError::Progress)?;
        let path = &candidate.path;
        let Some(key) = path.to_str() else {
            stats.skipped += 1;
            continue;
        };
        let stamp_before = candidate.stamp;
        let old = previous
            .query_row([key], |row| Ok((row.get(0)?, row.get(1)?, row.get(2)?)))
            .optional()?;
        if old == Some((stamp_before.0, stamp_before.1, true)) {
            stats.reused += 1;
        } else {
            // A read/open failure is retried next scan. Keep the last metadata for existing files.
            let file = match File::open(path) {
                Ok(file) => file,
                Err(_) => {
                    if old.is_some() {
                        remember.execute([key])?;
                    }
                    stats.skipped += 1;
                    continue;
                }
            };
            let audio = audio::decode(file, path);
            crate::analysis_control::checkpoint_io().map_err(FolderError::Progress)?;
            if stamp(&fs::metadata(path)?)? != stamp_before {
                if old.is_some() {
                    remember.execute([key])?;
                }
                stats.skipped += 1;
                continue;
            }
            let (size, modified) = stamp_before;
            match audio {
                Ok(audio) => store.execute(params![
                    key,
                    size,
                    modified,
                    audio.frames,
                    audio.sample_rate,
                    audio.channels,
                    None::<String>,
                    audio.sound,
                    audio.form as u8,
                    audio.tonal
                ])?,
                Err(error) => store.execute(params![
                    key,
                    size,
                    modified,
                    None::<i64>,
                    None::<i64>,
                    None::<i64>,
                    error.to_string(),
                    None::<Vec<u8>>,
                    None::<u8>,
                    None::<u8>
                ])?,
            };
            stats.read += 1;
        }
        remember.execute([key])?;
        link.execute(params![id, key])?;
    }
    if finish_membership {
        connection.execute(
            "DELETE FROM root_files WHERE root_id = ?1
           AND NOT EXISTS (SELECT 1 FROM seen WHERE seen.path = root_files.path)",
            [id],
        )?;
    }
    Ok(stats)
}

pub fn scan(
    connection: &mut Connection,
    selected: Option<Vec<String>>,
    out: &mut impl Write,
) -> Result<Scan> {
    let mut progress = Progress::new(out)?;
    if let Some(selected) = selected {
        let tx = connection.transaction_with_behavior(TransactionBehavior::Immediate)?;
        configure(&tx, selected)?;
        tx.commit()?;
    }
    crate::analysis_control::running(connection, "scan")?;
    connection.execute(
        "CREATE TEMP TABLE IF NOT EXISTS seen (path TEXT PRIMARY KEY) WITHOUT ROWID",
        [],
    )?;
    let mut inventory = Vec::new();
    for (id, path, _) in roots(connection)? {
        crate::analysis_control::checkpoint()?;
        match discover_folder(connection, &path, &mut progress) {
            Ok(candidates) => {
                connection.execute("UPDATE roots SET available=1 WHERE id=?1", [id])?;
                inventory.push((id, path, candidates));
            }
            Err(FolderError::Io(error)) => mark_unavailable(connection, id, &path, error)?,
            Err(FolderError::Db(error)) => return Err(error.into()),
            Err(FolderError::Progress(error)) => return Err(error.into()),
        }
    }
    let file_count: usize = inventory.iter().map(|(_, _, c)| c.len()).sum();
    let work_total: u64 = inventory
        .iter()
        .flat_map(|(_, _, c)| c)
        .map(|c| c.work)
        .sum();
    let mut done = 0;
    let mut work_done = 0;
    let mut total = Scan::default();
    progress.processing(done, file_count, work_done, work_total)?;
    for (id, path, candidates) in inventory {
        let end = done + candidates.len();
        let work_end = work_done + candidates.iter().map(|c| c.work).sum::<u64>();
        let batches = candidates.len().div_ceil(64).max(1);
        for number in 0..batches {
            crate::analysis_control::checkpoint()?;
            let chunk = &candidates
                [(number * 64).min(candidates.len())..((number + 1) * 64).min(candidates.len())];
            let tx = connection.transaction_with_behavior(TransactionBehavior::Immediate)?;
            let scanned = scan_folder(&tx, id, chunk, number == 0, number + 1 == batches, |work| {
                crate::analysis_control::checkpoint_io()?;
                if done != 0 {
                    progress.processing(done, file_count, work_done, work_total)?;
                }
                done += 1;
                work_done += work;
                Ok(())
            });
            match scanned {
                Ok(stats) => {
                    if number + 1 == batches {
                        tx.execute("UPDATE roots SET available=1 WHERE id=?1", [id])?;
                    }
                    tx.commit()?;
                    total.read += stats.read;
                    total.reused += stats.reused;
                    total.skipped += stats.skipped;
                }
                Err(FolderError::Io(error)) => {
                    drop(tx);
                    mark_unavailable(connection, id, &path, error)?;
                    break;
                }
                Err(FolderError::Db(error)) => return Err(error.into()),
                Err(FolderError::Progress(error)) => return Err(error.into()),
            }
        }
        done = end;
        work_done = work_end;
    }
    crate::analysis_control::checkpoint()?;
    if file_count != 0 {
        progress.processing(done, file_count, work_done, work_total)?;
    }
    progress.saving()?;
    connection.execute("DELETE FROM files WHERE NOT EXISTS (SELECT 1 FROM root_files WHERE root_files.path=files.path)",[])?;
    Ok(total)
}

fn mark_unavailable(
    connection: &Connection,
    id: i64,
    path: &str,
    error: io::Error,
) -> rusqlite::Result<()> {
    eprintln!("Folder scan incomplete: {path}: {error}");
    connection.execute(
        "UPDATE roots SET available = 0 WHERE id = ?1 AND available = 1",
        [id],
    )?;
    Ok(())
}

pub fn snapshot(
    connection: &mut Connection,
    requested_page: Option<i64>,
    out: &mut impl Write,
) -> Result<()> {
    let tx = connection.transaction()?;
    let (usable, failed): (i64, i64) = tx.query_row(
        "SELECT count(frames), count(*) - count(frames) FROM files",
        [],
        |r| Ok((r.get(0)?, r.get(1)?)),
    )?;
    let folder_rows = roots(&tx)?;
    let offline = folder_rows
        .iter()
        .filter(|(_, _, available)| !available)
        .count();
    let last_page = (usable - 1).max(0) / PAGE_SIZE;
    let page = requested_page.unwrap_or(0).min(last_page);
    writeln!(
        out,
        "INDEX\t{usable}\t{failed}\t{offline}\t{page}\t{last_page}"
    )?;
    for (_, path, _) in folder_rows {
        writeln!(out, "ROOT\t{}", hex::encode(path))?;
    }
    let engine = crate::classifier::engine()?;
    let pending = engine
        .as_ref()
        .map(|engine| crate::classifier::pending(&tx, engine))
        .transpose()?
        .unwrap_or(0);
    writeln!(
        out,
        "ENGINE\t{}\t{pending}",
        if engine.is_some() {
            "STANDALONE"
        } else {
            "NONE"
        }
    )?;
    let issues: usize = tx.query_row(
        "SELECT count(*) FROM audio_analysis a JOIN files f
        ON a.path=f.path AND a.size=f.size AND a.modified_ns=f.modified_ns
        WHERE a.category IS NULL AND (a.engine_key=?1 OR ?1 IS NULL)",
        [engine.as_ref().map(|e| e.key.as_str())],
        |row| row.get(0),
    )?;
    writeln!(out, "ANALYSIS_ISSUES\t{issues}")?;
    if requested_page.is_none() {
        let mut points = tx.prepare(
            "SELECT f.path, f.frames, f.sample_rate, f.sound, coalesce(a.form,f.sample_form), coalesce(a.note,f.tonal),
                    coalesce(s.category, nullif(c.category, 'LOOP')),
                    coalesce(s.form, CASE WHEN s.path IS NULL AND c.category = 'LOOP' THEN 'LOOP' END),
                    s.root, s.mode,
                    coalesce(d.category,CASE WHEN l.revision='transients-v1' AND l.category='DRUMS' THEN 'DRUMS' END,a.category),
                    a.features, f.size, f.modified_ns, f.channels, a.payload
             FROM files f LEFT JOIN category_feedback c
               ON f.path = c.path AND f.size = c.size AND f.modified_ns = c.modified_ns
             LEFT JOIN sample_feedback s
               ON f.path = s.path AND f.size = s.size AND f.modified_ns = s.modified_ns
             LEFT JOIN audio_analysis a ON f.path=a.path AND f.size=a.size AND f.modified_ns=a.modified_ns
               AND (a.engine_key=?1 OR ?1 IS NULL)
             LEFT JOIN loop_analysis l ON l.path=a.path AND l.size=a.size AND l.modified_ns=a.modified_ns
               AND l.engine_key=a.engine_key AND (l.revision=?2 OR l.revision='transients-v1') AND a.form=2 AND a.category='OTHER'
             LEFT JOIN loop_decisions d ON d.path=l.path AND d.size=l.size AND d.modified_ns=l.modified_ns
               AND d.engine_key=l.engine_key AND d.extraction_revision=l.revision
               AND l.revision=?2 AND d.decision_revision=?3
             WHERE f.frames IS NOT NULL ORDER BY f.path",
        )?;
        let mut rows = points.query(params![
            engine.as_ref().map(|e| e.key.as_str()),
            crate::loop_categories::VALID_REVISION,
            crate::loop_categories::DECISION_REVISION
        ])?;
        while let Some(row) = rows.next()? {
            let path: String = row.get(0)?;
            let frames: i64 = row.get(1)?;
            let sample_rate: i64 = row.get(2)?;
            let sound: Option<Vec<u8>> = row.get(3)?;
            let form: Option<u8> = row.get(4)?;
            let tonal: Option<u8> = row.get(5)?;
            let category: Option<String> = row.get(6)?;
            let corrected_form: Option<String> = row.get(7)?;
            let root: Option<String> = row.get(8)?;
            let mode: Option<String> = row.get(9)?;
            let mut detected: Option<String> = row.get(10)?;
            let native_features: Option<Vec<u8>> = row.get(11)?;
            let size: i64 = row.get(12)?;
            let modified: i64 = row.get(13)?;
            let channels: i64 = row.get(14)?;
            let payload: Option<String> = row.get(15)?;
            let mut facts = format!(
                "length={};rate={sample_rate};channels={channels};size={size};modified={}",
                frames as f64 / sample_rate as f64,
                modified as f64 / 1e9
            );
            if let Some(data) =
                payload.and_then(|text| serde_json::from_str::<serde_json::Value>(&text).ok())
            {
                if form == Some(2)
                    && detected.as_deref() == Some("OTHER")
                    && let Some(category) = crate::loop_categories::cached_bass(&data)
                {
                    detected = Some(category.to_owned());
                }
                for (key, field) in [
                    ("bits", "file_bit_depth_R"),
                    ("peak", "peak_db_R"),
                    ("rms", "rms_db_R"),
                    ("crest", "crest_factor_R"),
                    ("bpm", "bpm_R"),
                    ("bpm_confidence", "bpm_confidence_R"),
                    ("note_confidence", "base_note_confidence_R"),
                    ("note", "base_note_R"),
                ] {
                    if let Some(number) = data[field].as_f64().filter(|n| n.is_finite()) {
                        facts.push_str(&format!(";{key}={number}"));
                    }
                }
                if let Some(peaks) = data["peak_VR"].as_array() {
                    let values: Vec<String> = peaks
                        .iter()
                        .filter_map(|v| v.as_f64())
                        .filter(|v| v.is_finite())
                        .map(|v| v.to_string())
                        .collect();
                    if !values.is_empty() {
                        facts.push_str(&format!(";wave={}", values.join(",")));
                    }
                }
            }
            writeln!(
                out,
                "POINT\t{}\t{frames}\t{sample_rate}\t{}\t{}\t{}\t{}\t{}\t{}\t{}\t{}\t{}\t{facts}",
                hex::encode(path),
                sound.map(hex::encode).unwrap_or_default(),
                form.map(|form| form.to_string()).unwrap_or_default(),
                tonal.map(|tonal| tonal.to_string()).unwrap_or_default(),
                category.unwrap_or_default(),
                corrected_form.unwrap_or_default(),
                root.unwrap_or_default(),
                mode.unwrap_or_default(),
                detected.unwrap_or_default(),
                native_features.map(hex::encode).unwrap_or_default()
            )?;
        }
        return Ok(());
    }
    let mut samples = tx.prepare(
        "SELECT path FROM files WHERE frames IS NOT NULL ORDER BY path LIMIT ?1 OFFSET ?2",
    )?;
    for path in samples.query_map(params![PAGE_SIZE, page * PAGE_SIZE], |row| {
        row.get::<_, String>(0)
    })? {
        writeln!(out, "FILE\t{}", hex::encode(path?))?;
    }
    Ok(())
}
