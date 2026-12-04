//! Bounded child execution with no pipe deadlock and cleanup on early return.
use std::{
    fs::File,
    io::{Read, Seek, SeekFrom},
    process::{Child, Command, ExitStatus, Stdio},
    time::{Duration, Instant},
};

/// Fixed start-up allowance of an analyzer run; `limit` adds time for the audio it analyzes.
pub const BATCH_LIMIT: Duration = Duration::from_secs(30);
/// Start-up allowance when a single file is retried after its batch failed.
pub const FILE_LIMIT: Duration = Duration::from_secs(15);
/// No run may stall a scan for longer than this, however long its audio is.
const MAX_LIMIT: Duration = Duration::from_secs(15 * 60);
// Deliberately generous estimates: a deadline only exists to stop a hung analyzer.
const SECONDS_PER_FILE: f64 = 1.5;
const SECONDS_PER_AUDIO_SECOND: f64 = 0.25;
/// Cached result of a file that exceeded its time limit. It is not retried for the same revision.
pub const TIMEOUT_STATUS: &str = "error: analysis exceeded its time limit";
/// Dev.43–dev.46 gave every file 15 seconds. Those failures are retried once with a length-based limit.
pub const LEGACY_TIMEOUT_STATUS: &str = "error: analysis exceeded 15 seconds";

/// Analyzer worker count: half the logical processors, leaving headroom for Bitwig's audio engine.
pub fn jobs() -> usize {
    std::thread::available_parallelism()
        .map_or(2, |count| count.get() / 2)
        .clamp(2, 8)
}

/// Deadline for one analyzer run over `files` inputs holding `audio_seconds` of audio in total.
pub fn limit(base: Duration, files: usize, audio_seconds: f64, jobs: usize) -> Duration {
    let work = files as f64 * SECONDS_PER_FILE + audio_seconds.max(0.) * SECONDS_PER_AUDIO_SECOND;
    let workers = jobs.min(files).max(1) as f64;
    (base + Duration::from_secs_f64(work / workers)).min(MAX_LIMIT)
}

pub struct Outcome {
    pub status: Option<ExitStatus>,
    pub diagnostics: String,
    pub stopped: Option<crate::analysis_control::Stop>,
}
impl Outcome {
    pub fn success(&self) -> bool {
        self.status.is_some_and(|s| s.success())
    }
    pub fn timed_out(&self) -> bool {
        self.status.is_none() && self.stopped.is_none()
    }
}

struct OwnedChild(Child);
impl Drop for OwnedChild {
    fn drop(&mut self) {
        if self.0.try_wait().ok().flatten().is_none() {
            let _ = self.0.kill();
            let _ = self.0.wait();
        }
    }
}

pub fn run(command: &mut Command, limit: Duration) -> std::io::Result<Outcome> {
    let mut log: File = tempfile::tempfile()?;
    command
        .stdin(Stdio::null())
        .stdout(Stdio::null())
        .stderr(log.try_clone()?);
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        command.creation_flags(0x08000000);
    }
    let mut child = OwnedChild(command.spawn()?);
    let started = Instant::now();
    let mut stopped = None;
    let status = loop {
        if let Some(status) = child.0.try_wait()? {
            break Some(status);
        }
        if let Some(reason) = crate::analysis_control::stop_requested() {
            stopped = Some(reason);
            child.0.kill()?;
            child.0.wait()?;
            break None;
        }
        if started.elapsed() >= limit {
            child.0.kill()?;
            child.0.wait()?;
            break None;
        }
        std::thread::sleep(Duration::from_millis(50));
    };
    log.seek(SeekFrom::Start(0))?;
    let mut bytes = Vec::new();
    log.take(4096).read_to_end(&mut bytes)?;
    Ok(Outcome {
        status,
        diagnostics: String::from_utf8_lossy(&bytes).into_owned(),
        stopped,
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn deadlines_grow_with_audio_and_shrink_with_workers() {
        let short = limit(BATCH_LIMIT, 64, 64., 4);
        let long = limit(BATCH_LIMIT, 64, 64. * 300., 4);
        assert!(short >= BATCH_LIMIT && long > short);
        assert!(limit(BATCH_LIMIT, 64, 640., 8) < limit(BATCH_LIMIT, 64, 640., 2));
        // One file cannot use more than one worker.
        assert_eq!(limit(FILE_LIMIT, 1, 60., 8), limit(FILE_LIMIT, 1, 60., 1));
        assert_eq!(limit(BATCH_LIMIT, 1, 1e9, 1), MAX_LIMIT);
        assert!((2..=8).contains(&jobs()));
    }

    #[test]
    #[cfg(windows)]
    fn kills_and_reaps_a_busy_process_at_deadline() {
        let mut command = Command::new("powershell.exe");
        command.args([
            "-NoProfile",
            "-NonInteractive",
            "-Command",
            "[Console]::Error.WriteLine('started'); while ($true) {}",
        ]);
        let start = Instant::now();
        let result = run(&mut command, Duration::from_secs(2)).unwrap();
        assert!(result.timed_out());
        assert!(start.elapsed() < Duration::from_secs(10));
        assert!(result.diagnostics.contains("started"));
    }
}
