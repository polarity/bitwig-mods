use std::fs::File;
use std::path::Path;

use crate::rhythm::Form;
use crate::sound::Analysis;
use symphonia::core::{
    codecs::audio::AudioDecoderOptions,
    errors::Error,
    formats::{FormatOptions, TrackType, probe::Hint},
    io::{MediaSource, MediaSourceStream},
    meta::MetadataOptions,
};

pub struct Audio {
    pub frames: i64,
    pub sample_rate: u32,
    pub channels: usize,
    pub sound: Vec<u8>,
    pub form: Form,
    pub tonal: u8,
}

/// Decode a bounded prefix for transient classification; never retain an entire long file.
pub fn prefix(path: &Path) -> Result<(u32, Vec<f32>), Error> {
    fn read(source: Box<dyn MediaSource>, path: &Path) -> Result<(u32, Vec<f32>), Error> {
        let mut hint = Hint::new();
        if let Some(ext) = path.extension().and_then(|v| v.to_str()) {
            hint.with_extension(ext);
        }
        let mut format = symphonia::default::get_probe().probe(
            &hint,
            MediaSourceStream::new(source, Default::default()),
            FormatOptions::default(),
            MetadataOptions::default(),
        )?;
        let track = format
            .default_track(TrackType::Audio)
            .ok_or(Error::DecodeError("no audio track"))?;
        let id = track.id;
        let params = track
            .codec_params
            .as_ref()
            .and_then(|p| p.audio())
            .ok_or(Error::DecodeError("missing audio codec parameters"))?;
        let mut decoder = symphonia::default::get_codecs()
            .make_audio_decoder(params, &AudioDecoderOptions::default())?;
        let mut rate = 0;
        let mut mono = Vec::new();
        let mut right = Vec::new();
        let mut copied: Vec<f32> = Vec::new();
        while let Some(packet) = format.next_packet()? {
            crate::analysis_control::checkpoint_io()?;
            if packet.track_id != id {
                continue;
            }
            let samples = decoder.decode(&packet)?;
            let next_rate = samples.spec().rate();
            let channels = samples.spec().channels().count();
            if next_rate == 0
                || next_rate > 192_000
                || channels == 0
                || channels > 2
                || (rate != 0 && rate != next_rate)
            {
                return Err(Error::DecodeError("unsupported loop audio format"));
            }
            rate = next_rate;
            samples.copy_to_vec_interleaved(&mut copied);
            for frame in copied
                .chunks_exact(channels)
                .take((rate as usize * 12).saturating_sub(mono.len()))
            {
                let clean = |v: f32| if v.is_finite() { v.clamp(-1., 1.) } else { 0. };
                mono.push(clean(frame[0]));
                right.push(clean(frame[channels - 1]));
            }
            if mono.len() >= rate as usize * 12 {
                break;
            }
        }
        if mono.is_empty() {
            return Err(Error::DecodeError("empty audio"));
        }
        // Select one channel for the entire prefix, avoiding phase cancellation
        // and waveform discontinuities from switching channels between samples.
        let energy = |pcm: &[f32]| pcm.iter().map(|v| f64::from(*v).powi(2)).sum::<f64>();
        if energy(&right) > energy(&mono) {
            mono = right;
        }
        Ok((rate, mono))
    }
    match read(Box::new(File::open(path)?), path) {
        Err(Error::DecodeError(
            "wav: malformed fmt_pcm chunk" | "wav: malformed fmt_ieee chunk",
        )) => read(
            Box::new(crate::wave::ExtendedFormat::new(File::open(path)?)?),
            path,
        ),
        result => result,
    }
}

pub fn supported(path: &Path) -> bool {
    path.extension()
        .and_then(|ext| ext.to_str())
        .is_some_and(|ext| {
            ["wav", "wave", "aiff", "aif", "aifc", "flac"]
                .iter()
                .any(|supported| ext.eq_ignore_ascii_case(supported))
        })
}

pub fn decode(file: File, path: &Path) -> Result<Audio, Error> {
    match decode_source(Box::new(file), path) {
        Err(Error::DecodeError(
            "wav: malformed fmt_pcm chunk" | "wav: malformed fmt_ieee chunk",
        )) => {
            // Some sample packs include vendor extension bytes in ordinary PCM/float fmt chunks.
            // Retry through a bounded, read-only header view; never rewrite the sample file.
            let source = crate::wave::ExtendedFormat::new(File::open(path)?)?;
            decode_source(Box::new(source), path)
        }
        result => result,
    }
}

fn decode_source(source: Box<dyn MediaSource>, path: &Path) -> Result<Audio, Error> {
    let mut hint = Hint::new();
    if let Some(ext) = path.extension().and_then(|ext| ext.to_str()) {
        hint.with_extension(&ext.to_ascii_lowercase());
    }
    let stream = MediaSourceStream::new(source, Default::default());
    let mut format = symphonia::default::get_probe().probe(
        &hint,
        stream,
        FormatOptions::default(),
        MetadataOptions::default(),
    )?;
    let track = format
        .default_track(TrackType::Audio)
        .ok_or(Error::DecodeError("no audio track"))?;
    let id = track.id;
    let expected_frames = track.num_frames;
    let parameters = track
        .codec_params
        .as_ref()
        .and_then(|params| params.audio())
        .ok_or(Error::DecodeError("missing audio codec parameters"))?;
    let mut decoder = symphonia::default::get_codecs()
        .make_audio_decoder(parameters, &AudioDecoderOptions::default())?;
    let mut frames = 0u64;
    let mut sample_rate = 0;
    let mut channels = 0;
    let mut analysis = None;
    while let Some(packet) = format.next_packet()? {
        crate::analysis_control::checkpoint_io()?;
        if packet.track_id == id {
            let samples = decoder.decode(&packet)?;
            sample_rate = samples.spec().rate();
            channels = samples.spec().channels().count();
            let packet_frames = samples.frames() as u64;
            analysis
                .get_or_insert_with(|| Analysis::new(sample_rate, expected_frames))
                .push(samples, frames);
            frames += packet_frames;
        }
    }
    if frames == 0 || sample_rate == 0 || channels == 0 {
        return Err(Error::DecodeError("empty audio"));
    }
    if expected_frames.is_some_and(|expected| expected > frames) {
        return Err(Error::DecodeError("truncated audio"));
    }
    let (sound, form, tonal) = analysis
        .expect("nonempty audio has analysis")
        .finish(frames as f32 / sample_rate as f32);
    Ok(Audio {
        frames: i64::try_from(frames).map_err(|_| Error::DecodeError("too many frames"))?,
        sample_rate,
        channels,
        sound,
        form,
        tonal,
    })
}
