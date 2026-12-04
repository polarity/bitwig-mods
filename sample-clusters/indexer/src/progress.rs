use std::io::{self, Write};
use std::time::{Duration, Instant};

pub struct Progress<'a> {
    out: &'a mut dyn Write,
    last_update: Instant,
    pub found: usize,
}

impl<'a> Progress<'a> {
    pub fn new(out: &'a mut dyn Write) -> io::Result<Self> {
        writeln!(out, "PROGRESS\tDISCOVER\t0")?;
        out.flush()?;
        Ok(Self {
            out,
            last_update: Instant::now(),
            found: 0,
        })
    }

    pub fn discovered(&mut self) -> io::Result<()> {
        self.found += 1;
        if self.due() {
            writeln!(self.out, "PROGRESS\tDISCOVER\t{}", self.found)?;
            self.flush()?;
        }
        Ok(())
    }

    pub fn processing(
        &mut self,
        done: usize,
        total: usize,
        work_done: u64,
        work_total: u64,
    ) -> io::Result<()> {
        if done == 0 || done == total || self.due() {
            writeln!(
                self.out,
                "PROGRESS\tPROCESS\t{done}\t{total}\t{work_done}\t{work_total}"
            )?;
            self.flush()?;
        }
        Ok(())
    }

    pub fn saving(&mut self) -> io::Result<()> {
        writeln!(self.out, "PROGRESS\tSAVE")?;
        self.flush()
    }

    fn due(&self) -> bool {
        self.last_update.elapsed() >= Duration::from_millis(250)
    }

    fn flush(&mut self) -> io::Result<()> {
        self.out.flush()?;
        self.last_update = Instant::now();
        Ok(())
    }
}
