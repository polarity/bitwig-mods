//! Durable run state and cooperative pause/host-exit handling.
use rusqlite::Connection;
use std::{
    fs::{File, OpenOptions},
    io,
    path::{Path, PathBuf},
    sync::{
        OnceLock,
        atomic::{AtomicBool, AtomicU8, Ordering},
    },
};

type Result<T> = std::result::Result<T, Box<dyn std::error::Error>>;
static SIGNAL: AtomicU8 = AtomicU8::new(0);
static STARTED: AtomicBool = AtomicBool::new(false);
static PAUSE_FILE: OnceLock<Option<PathBuf>> = OnceLock::new();
#[cfg(windows)]
static HOST: OnceLock<Option<Host>> = OnceLock::new();

#[derive(Clone, Copy, Debug, PartialEq)]
pub enum Stop {
    Paused,
    Interrupted,
}
impl std::fmt::Display for Stop {
    fn fmt(&self, out: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        out.write_str(match self {
            Self::Paused => "Analysis paused",
            Self::Interrupted => "Analysis interrupted",
        })
    }
}
impl std::error::Error for Stop {}

pub fn initialize() {
    PAUSE_FILE.get_or_init(|| std::env::var_os("SAMPLE_CLUSTERS_PAUSE_FILE").map(PathBuf::from));
    #[cfg(windows)]
    HOST.get_or_init(|| {
        std::env::var("SAMPLE_CLUSTERS_HOST_PID")
            .ok()?
            .parse()
            .ok()
            .and_then(Host::open)
    });
}

pub fn stop_requested() -> Option<Stop> {
    if SIGNAL.load(Ordering::Acquire) == 0 {
        let file_signal = PAUSE_FILE
            .get()
            .and_then(|p| p.as_ref())
            .and_then(|p| std::fs::read_to_string(p).ok());
        let next = match file_signal.as_deref().map(str::trim) {
            Some("pause") => 1,
            Some("interrupt") => 2,
            _ => 0,
        };
        #[cfg(windows)]
        let next = if next == 0
            && HOST
                .get()
                .and_then(|host| host.as_ref())
                .is_some_and(Host::exited)
        {
            2
        } else {
            next
        };
        if next != 0 {
            let _ = SIGNAL.compare_exchange(0, next, Ordering::AcqRel, Ordering::Acquire);
        }
    }
    match SIGNAL.load(Ordering::Acquire) {
        1 => Some(Stop::Paused),
        2 => Some(Stop::Interrupted),
        _ => None,
    }
}

pub fn checkpoint() -> Result<()> {
    match stop_requested() {
        Some(reason) => Err(reason.into()),
        None => Ok(()),
    }
}
pub fn checkpoint_io() -> io::Result<()> {
    match stop_requested() {
        Some(reason) => Err(io::Error::new(io::ErrorKind::Interrupted, reason)),
        None => Ok(()),
    }
}

fn lock_path(database: &Path) -> PathBuf {
    database.with_extension("analysis.lock")
}
pub fn acquire(database: &Path) -> Result<File> {
    let file = OpenOptions::new()
        .read(true)
        .write(true)
        .create(true)
        .truncate(false)
        .open(lock_path(database))?;
    file.try_lock().map_err(|error| {
        io::Error::other(format!("Another analysis owns this library: {error}"))
    })?;
    Ok(file)
}

pub fn schema(db: &Connection) -> rusqlite::Result<()> {
    db.execute_batch(
        "CREATE TABLE IF NOT EXISTS analysis_run (
        id INTEGER PRIMARY KEY CHECK(id=1), state TEXT NOT NULL, phase TEXT NOT NULL, signal TEXT
    );",
    )?;
    let columns = {
        let mut query = db.prepare("PRAGMA table_info(analysis_run)")?;
        query
            .query_map([], |row| row.get::<_, String>(1))?
            .collect::<rusqlite::Result<Vec<_>>>()?
    };
    if !columns.iter().any(|name| name == "signal") {
        db.execute("ALTER TABLE analysis_run ADD COLUMN signal TEXT", [])?;
    }
    let initialized: bool = db.query_row(
        "SELECT EXISTS(SELECT 1 FROM analysis_run WHERE id=1)",
        [],
        |row| row.get(0),
    )?;
    if !initialized {
        db.execute(
            "INSERT OR IGNORE INTO analysis_run(id,state,phase) VALUES(1,'idle','idle')",
            [],
        )?;
    }
    Ok(())
}
pub fn phase(db: &Connection) -> rusqlite::Result<String> {
    db.query_row("SELECT phase FROM analysis_run WHERE id=1", [], |r| {
        r.get(0)
    })
}
pub fn running(db: &Connection, phase: &str) -> rusqlite::Result<()> {
    let signal = PAUSE_FILE
        .get()
        .and_then(|path| path.as_ref())
        .map(|path| path.to_string_lossy().into_owned());
    db.execute(
        "UPDATE analysis_run SET state='running',phase=?1,signal=?2 WHERE id=1",
        rusqlite::params![phase, signal],
    )?;
    STARTED.store(true, Ordering::Release);
    Ok(())
}
pub fn started() -> bool {
    STARTED.load(Ordering::Acquire)
}
pub fn finish(db: &Connection, stopped: Option<Stop>) -> rusqlite::Result<()> {
    let state = match stopped {
        Some(Stop::Paused) => "paused",
        Some(Stop::Interrupted) => "interrupted",
        None => "idle",
    };
    db.execute(
        "UPDATE analysis_run SET state=?1,phase=CASE WHEN ?1='idle' THEN 'idle' ELSE phase END,
        signal=CASE WHEN ?1='idle' THEN NULL ELSE signal END WHERE id=1",
        [state],
    )?;
    Ok(())
}
pub fn write_state(db: &Connection, database: &Path, out: &mut impl io::Write) -> Result<()> {
    let (mut state, phase, signal): (String, String, Option<String>) = db.query_row(
        "SELECT state,phase,signal FROM analysis_run WHERE id=1",
        [],
        |r| Ok((r.get(0)?, r.get(1)?, r.get(2)?)),
    )?;
    // A held OS lock identifies a live owner. The kernel releases it on a crash.
    if state == "running"
        && let Ok(lock) = acquire(database)
    {
        // Honor a manual pause even if the host died before the worker could acknowledge it.
        state = if signal
            .and_then(|path| std::fs::read_to_string(path).ok())
            .is_some_and(|text| text.trim() == "pause")
        {
            "paused"
        } else {
            "interrupted"
        }
        .into();
        drop(lock);
    }
    writeln!(out, "ANALYSIS_RUN\t{state}\t{phase}")?;
    Ok(())
}

#[cfg(windows)]
struct Host(usize);
#[cfg(windows)]
#[link(name = "kernel32")]
unsafe extern "system" {
    #[link_name = "OpenProcess"]
    fn open_process(access: u32, inherit: i32, pid: u32) -> *mut std::ffi::c_void;
    #[link_name = "WaitForSingleObject"]
    fn wait_for_single_object(handle: *mut std::ffi::c_void, millis: u32) -> u32;
    #[link_name = "CloseHandle"]
    fn close_handle(handle: *mut std::ffi::c_void) -> i32;
}
#[cfg(windows)]
impl Host {
    fn open(pid: u32) -> Option<Self> {
        let handle = unsafe { open_process(0x0010_0000, 0, pid) };
        (!handle.is_null()).then_some(Self(handle as usize))
    }
    fn exited(&self) -> bool {
        unsafe { wait_for_single_object(self.0 as *mut _, 0) == 0 }
    }
}
#[cfg(windows)]
impl Drop for Host {
    fn drop(&mut self) {
        unsafe {
            close_handle(self.0 as *mut _);
        }
    }
}
