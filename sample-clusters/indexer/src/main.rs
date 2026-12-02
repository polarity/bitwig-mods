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
    let page = match args.next() {
        Some(output) if output == "map" => None,
        Some(output) => Some(output.to_string_lossy().parse::<i64>()?),
        None => Some(0),
    };
    if page.is_some_and(|page| page < 0) || args.next().is_some() {
        return Err(
            "Usage: sample-clusters-indexer <db> <snapshot|scan|configure|analyze|feedback> [page|map]"
                .into(),
        );
    }
    let mut connection = index::open(&database)?;
    let out = &mut io::BufWriter::new(io::stdout().lock());
    match command.to_str() {
        Some("snapshot") => {}
        Some("analyze") => {
            classifier::analyze(&mut connection, out)?;
            loop_categories::analyze(&mut connection, out)?;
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
            classifier::analyze(&mut connection, out)?;
            loop_categories::analyze(&mut connection, out)?;
            writeln!(
                out,
                "SCAN\t{}\t{}\t{}",
                stats.read, stats.reused, stats.skipped
            )?;
        }
        _ => return Err("Unknown index command".into()),
    }
    index::snapshot(&mut connection, page, out)?;
    out.flush()?;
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
