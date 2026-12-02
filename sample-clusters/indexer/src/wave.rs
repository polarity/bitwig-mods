//! A bounded virtual view of legacy WAV headers with surplus PCM/float format bytes.

use std::fs::File;
use std::io::{self, Read, Seek, SeekFrom};
use symphonia::core::io::MediaSource;

pub struct ExtendedFormat {
    file: File,
    prefix: Vec<u8>,
    tail: u64,
    length: u64,
    position: u64,
}

fn invalid() -> io::Error {
    io::Error::new(
        io::ErrorKind::InvalidData,
        "unsupported extended WAV header",
    )
}

impl ExtendedFormat {
    pub fn new(mut file: File) -> io::Result<Self> {
        const MAX_HEADER: u64 = 1_048_576;
        let length = file.metadata()?.len();
        let mut header = [0; 12];
        file.read_exact(&mut header)?;
        if &header[..4] != b"RIFF" || &header[8..] != b"WAVE" {
            return Err(invalid());
        }
        let riff_end = u32::from_le_bytes(header[4..8].try_into().unwrap()) as u64 + 8;
        if riff_end > length || riff_end < 36 {
            return Err(invalid());
        }
        let mut offset = 12;
        while offset + 8 <= riff_end && offset + 8 <= MAX_HEADER {
            file.seek(SeekFrom::Start(offset))?;
            let mut chunk = [0; 8];
            file.read_exact(&mut chunk)?;
            let size = u32::from_le_bytes(chunk[4..].try_into().unwrap()) as u64;
            let end = offset + 8 + size + size % 2;
            if end > riff_end || end > MAX_HEADER || &chunk[..4] == b"data" {
                return Err(invalid());
            }
            if &chunk[..4] == b"fmt " {
                if size <= 18 {
                    return Err(invalid());
                }
                let mut format = [0; 16];
                file.read_exact(&mut format)?;
                let tag = u16::from_le_bytes(format[..2].try_into().unwrap());
                let channels = u16::from_le_bytes(format[2..4].try_into().unwrap());
                let rate = u32::from_le_bytes(format[4..8].try_into().unwrap());
                let bytes_per_second = u32::from_le_bytes(format[8..12].try_into().unwrap());
                let align = u16::from_le_bytes(format[12..14].try_into().unwrap());
                let bits = u16::from_le_bytes(format[14..16].try_into().unwrap());
                if !(channels == 1 || channels == 2)
                    || rate == 0
                    || !matches!((tag, bits), (1, 8 | 16 | 24 | 32) | (3, 32 | 64))
                    || u32::from(align) != u32::from(channels) * u32::from(bits / 8)
                    || rate.checked_mul(u32::from(align)) != Some(bytes_per_second)
                {
                    return Err(invalid());
                }
                // Preserve all preceding chunks and the core format. Omit only the extension.
                let mut prefix = vec![0; (offset + 24) as usize];
                file.seek(SeekFrom::Start(0))?;
                file.read_exact(&mut prefix)?;
                let removed = end - prefix.len() as u64;
                prefix[4..8].copy_from_slice(&((riff_end - 8 - removed) as u32).to_le_bytes());
                prefix[offset as usize + 4..offset as usize + 8]
                    .copy_from_slice(&16u32.to_le_bytes());
                file.seek(SeekFrom::Start(end))?;
                return Ok(Self {
                    file,
                    prefix,
                    tail: end,
                    length: length - removed,
                    position: 0,
                });
            }
            offset = end;
        }
        Err(invalid())
    }
}

impl Read for ExtendedFormat {
    fn read(&mut self, output: &mut [u8]) -> io::Result<usize> {
        let prefix_len = self.prefix.len() as u64;
        if self.position < prefix_len {
            let start = self.position as usize;
            let count = output.len().min(self.prefix.len() - start);
            output[..count].copy_from_slice(&self.prefix[start..start + count]);
            self.position += count as u64;
            return Ok(count);
        }
        let count = self.file.read(output)?;
        self.position += count as u64;
        Ok(count)
    }
}

impl Seek for ExtendedFormat {
    fn seek(&mut self, from: SeekFrom) -> io::Result<u64> {
        let position = match from {
            SeekFrom::Start(value) => i128::from(value),
            SeekFrom::Current(value) => i128::from(self.position) + i128::from(value),
            SeekFrom::End(value) => i128::from(self.length) + i128::from(value),
        };
        let position = u64::try_from(position).map_err(|_| invalid())?;
        let physical = self
            .tail
            .checked_add(position.saturating_sub(self.prefix.len() as u64))
            .ok_or_else(invalid)?;
        self.file.seek(SeekFrom::Start(physical))?;
        self.position = position;
        Ok(position)
    }
}

impl MediaSource for ExtendedFormat {
    fn is_seekable(&self) -> bool {
        true
    }
    fn byte_len(&self) -> Option<u64> {
        Some(self.length)
    }
}
