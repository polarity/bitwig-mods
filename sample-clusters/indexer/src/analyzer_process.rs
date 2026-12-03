//! Bounded child execution with no pipe deadlock and cleanup on early return.
use std::{
    fs::File,
    io::{Read, Seek, SeekFrom},
    process::{Child, Command, ExitStatus, Stdio},
    time::{Duration, Instant},
};

pub const BATCH_LIMIT: Duration = Duration::from_secs(60);
pub const FILE_LIMIT: Duration = Duration::from_secs(15);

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
