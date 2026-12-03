mod analysis_control;
mod analyzer_process;
mod audio;
mod classifier;
mod index;
mod loop_categories;
mod progress;
mod rhythm;
mod sound;
mod tonal;
mod wave;

use std::io::{self, BufRead, Write};
use std::path::PathBuf;
use std::process::ExitCode;

fn run() -> Result<(), Box<dyn std::error::Error>> {
    let mut args = std::env::args_os().skip(1);
    let database = PathBuf::from(args.next().ok_or("Missing database path")?);
    let command = args.next().ok_or("Missing index command")?;
    // "none" skips the index listing; the caller already holds the map and applies its own change.
    let mut listing = true;
    let page = match args.next() {
        Some(output) if output == "map" => None,
        Some(output) if output == "none" => {
            listing = false;
            None
        }
        Some(output) => Some(output.to_string_lossy().parse::<i64>()?),
        None => Some(0),
    };
    if page.is_some_and(|page| page < 0) || args.next().is_some() {
        return Err(
            "Usage: sample-clusters-indexer <db> <snapshot|scan|configure|analyze|resume|feedback> [page|map|none]"
                .into(),
        );
    }
    analysis_control::initialize();
    let mut connection = index::open(&database)?;
    let working = matches!(
        command.to_str(),
        Some("scan" | "configure" | "analyze" | "resume")
    );
    let _ownership = if working {
        Some(analysis_control::acquire(&database)?)
    } else {
        None
    };
    let out = &mut io::BufWriter::new(io::stdout().lock());
    let result = (|| -> Result<(), Box<dyn std::error::Error>> {
        match command.to_str() {
            Some("snapshot") => {}
            Some("analyze" | "resume") => {
                if command == "resume" {
                    let phase = analysis_control::phase(&connection)?;
                    analysis_control::running(
                        &connection,
                        if phase == "scan" { "scan" } else { "native" },
                    )?;
                    if phase == "scan" || index::revisions_changed(&connection)? {
                        analysis_control::running(&connection, "scan")?;
                        index::scan(&mut connection, None, out)?;
                    }
                }
                analyze_remaining(&mut connection, out)?;
            }
            Some("feedback") => {
                let mut lines = io::stdin().lock().lines();
                let path = lines.next().ok_or("Missing sample path")??;
                let fields = lines.take(5).collect::<io::Result<Vec<_>>>()?;
                let path = String::from_utf8(hex::decode(path)?)?;
                if let [category] = fields.as_slice() {
                    index::record_category(&connection, &path, category)?;
                } else {
                    index::record_feedback(&connection, &path, &fields)?;
                }
                writeln!(out, "FEEDBACK")?;
            }
            Some("scan" | "configure") => {
                let selected = if command == "configure" {
                    let mut selected = Vec::new();
                    for line in io::stdin().lock().lines() {
                        let line = line?;
                        if line.is_empty() {
                            return Err("Empty folder entry".into());
                        }
                        selected.push(String::from_utf8(hex::decode(line)?)?);
                    }
                    Some(selected)
                } else {
                    None
                };
                let stats = index::scan(&mut connection, selected, out)?;
                analyze_remaining(&mut connection, out)?;
                writeln!(
                    out,
                    "SCAN\t{}\t{}\t{}",
                    stats.read, stats.reused, stats.skipped
                )?;
            }
            _ => return Err("Unknown index command".into()),
        }
        Ok(())
    })();
    if working {
        if let Some(reason) = analysis_control::stop_requested() {
            analysis_control::finish(&connection, Some(reason))?;
        } else if let Err(error) = result {
            if analysis_control::started() {
                analysis_control::finish(&connection, Some(analysis_control::Stop::Interrupted))?;
            }
            return Err(error);
        } else {
            analysis_control::finish(&connection, None)?;
        }
    } else {
        result?;
    }
    if listing {
        analysis_control::write_state(&connection, &database, out)?;
        index::snapshot(&mut connection, page, out)?;
    }
    out.flush()?;
    Ok(())
}

fn analyze_remaining(
    connection: &mut rusqlite::Connection,
    out: &mut impl Write,
) -> Result<(), Box<dyn std::error::Error>> {
    analysis_control::checkpoint()?;
    analysis_control::running(connection, "native")?;
    classifier::analyze(connection, out)?;
    analysis_control::checkpoint()?;
    analysis_control::running(connection, "transients")?;
    loop_categories::analyze(connection, out)?;
    analysis_control::checkpoint()?;
    Ok(())
}

fn main() -> ExitCode {
    match run() {
        Ok(()) => ExitCode::SUCCESS,
        Err(error) => {
            eprintln!("{error}");
            ExitCode::FAILURE
        }
    }
}
