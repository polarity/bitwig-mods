use std::f32::consts::TAU;
use std::sync::OnceLock;
use symphonia::core::audio::GenericAudioBufferRef;

use crate::rhythm::{Form, Rhythm};
use crate::tonal::Tonal;

const FFT: usize = 1024;
const WINDOWS: usize = 12;
const BANDS: usize = 8;
const FEATURES: usize = 38;

pub struct Analysis {
    positions: [u64; WINDOWS],
    input: [f32; FFT],
    copied: Vec<f32>,
    windows: [Window; WINDOWS],
    next: usize,
    filled: usize,
    stride: usize,
    rate: f32,
    rhythm: Rhythm,
    tonal: Tonal,
}

#[derive(Clone, Copy, Default)]
struct Window {
    bands: [f32; BANDS],
    rms: f32,
    peak: f32,
    brightness: f32,
    pitch: f32,
    tonality: f32,
}

impl Analysis {
    pub fn new(rate: u32, length: Option<u64>) -> Self {
        let stride = ((rate + 11_025) / 22_050).max(1) as usize;
        // Keep the first transient and spread the remaining windows over the sound.
        let available = length.unwrap_or(u64::from(rate) * 3);
        let span = available.saturating_sub((FFT * stride) as u64);
        let positions = std::array::from_fn(|i| {
            let fraction = i as f64 / (WINDOWS - 1) as f64;
            ((span as f64 * fraction.powi(2)) / stride as f64).floor() as u64 * stride as u64
        });
        Self {
            positions,
            input: [0.; FFT],
            copied: Vec::new(),
            windows: [Window::default(); WINDOWS],
            next: 0,
            filled: 0,
            stride,
            rate: rate as f32 / stride as f32,
            rhythm: Rhythm::new(rate),
            tonal: Tonal::new(rate),
        }
    }

    pub fn push(&mut self, audio: GenericAudioBufferRef<'_>, start: u64) {
        let end = start + audio.frames() as u64;
        let needs_spectrum = self.next < WINDOWS && end > self.positions[self.next];
        if !self.rhythm.needs_audio() && !self.tonal.needs_audio() && !needs_spectrum {
            return;
        }
        let channels = audio.spec().channels().count();
        audio.copy_to_vec_interleaved(&mut self.copied);
        self.rhythm.push(&self.copied, channels, start);
        self.tonal.push(&self.copied, channels);
        if !needs_spectrum {
            return;
        }
        while self.next < WINDOWS {
            let position = self.positions[self.next];
            let mut frame = position + (self.filled * self.stride) as u64;
            if frame < start {
                // Windows may overlap across packet boundaries. Resume at the next
                // available frame and preserve the window's time alignment.
                let missed = (start - frame).div_ceil(self.stride as u64) as usize;
                self.filled = (self.filled + missed).min(FFT);
                frame += (missed * self.stride) as u64;
            }
            while frame < end && self.filled < FFT {
                let offset = (frame - start) as usize * channels;
                let values = &self.copied[offset..offset + channels];
                let sample = values.iter().copied().sum::<f32>() / channels as f32;
                self.input[self.filled] = if sample.is_finite() {
                    sample.clamp(-4., 4.)
                } else {
                    0.
                };
                self.filled += 1;
                frame += self.stride as u64;
            }
            if self.filled != FFT {
                break;
            }
            self.save();
            // Advance overlapping windows in short samples using the same decoded
            // time range. Samples carried over from the previous packet are kept.
            if self.next < WINDOWS {
                let shift =
                    (self.positions[self.next] - position).div_ceil(self.stride as u64) as usize;
                if shift < FFT {
                    self.input.copy_within(shift.., 0);
                    self.filled = FFT - shift;
                    self.input[self.filled..].fill(0.);
                } else {
                    self.input.fill(0.);
                }
            }
        }
    }

    fn save(&mut self) {
        self.windows[self.next] = describe(&self.input, self.rate);
        self.next += 1;
        self.filled = 0;
    }

    pub fn finish(mut self, seconds: f32) -> (Vec<u8>, Form, u8) {
        if self.filled > 0 && self.next < WINDOWS {
            self.input[self.filled..].fill(0.);
            self.save();
        }
        let windows = &self.windows[..self.next];
        let mut features = [0.; FEATURES];
        let max_rms = windows.iter().map(|w| w.rms).fold(0., f32::max);
        let mut sums = [0.; 3];
        let mut pitch_weight = 0.;
        let mut mean_rms = 0.;
        let mut peak = 0.0f32;
        let mut envelope_counts = [0; 8];
        let active = windows
            .iter()
            .position(|w| w.rms > max_rms * 0.02)
            .unwrap_or(0);
        let end = windows
            .iter()
            .rposition(|w| w.rms > max_rms * 0.02)
            .map_or(windows.len(), |i| i + 1);
        let length = end - active;
        for (i, w) in windows[active..end].iter().enumerate() {
            let temporal = 1 + usize::from(i * 3 >= length);
            for group in [0, temporal] {
                for (band, energy) in w.bands.iter().enumerate() {
                    features[group * BANDS + band] += energy * w.rms;
                }
                sums[group] += w.rms;
            }
            let bin = i * 8 / length;
            features[24 + bin] += w.rms / max_rms.max(1e-8);
            envelope_counts[bin] += 1;
            features[32] += w.brightness * w.rms;
            let pitched = w.tonality * w.rms;
            features[33] += w.pitch * pitched;
            pitch_weight += pitched;
            mean_rms += w.rms * w.rms;
            peak = peak.max(w.peak);
        }
        for (group, total) in sums.into_iter().enumerate() {
            for value in &mut features[group * BANDS..(group + 1) * BANDS] {
                *value /= total.max(1e-8);
            }
        }
        for (value, count) in features[24..32].iter_mut().zip(envelope_counts) {
            *value /= count.max(1) as f32;
        }
        features[32] /= sums[0].max(1e-8);
        features[33] /= pitch_weight.max(1e-8);
        features[34] = pitch_weight / sums[0].max(1e-8);
        let rms = (mean_rms / length.max(1) as f32).sqrt();
        features[35] = (1. + rms.max(1e-8).log10() / 4.).clamp(0., 1.);
        features[36] = ((seconds.max(0.01).log10() + 2.) / 5.).clamp(0., 1.);
        features[37] = ((peak / rms.max(1e-8)).max(1.).log2() / 6.).clamp(0., 1.);
        (
            features.into_iter().flat_map(f32::to_le_bytes).collect(),
            self.rhythm.classify(seconds),
            self.tonal.finish(),
        )
    }
}

pub struct Spectrum<const N: usize> {
    taper: [f32; N],
    reverse: [usize; N],
    roots: Vec<(f32, f32)>,
}

impl<const N: usize> Spectrum<N> {
    pub fn new() -> Self {
        Self {
            taper: std::array::from_fn(|i| 0.5 - 0.5 * (TAU * i as f32 / N as f32).cos()),
            reverse: std::array::from_fn(|i| i.reverse_bits() >> (usize::BITS - N.ilog2())),
            roots: (0..N / 2)
                .map(|i| {
                    let (sin, cos) = (-TAU * i as f32 / N as f32).sin_cos();
                    (cos, sin)
                })
                .collect(),
        }
    }

    pub fn power(&self, samples: &[f32; N], length: usize) -> [f32; N] {
        let mean = samples[..length].iter().sum::<f32>() / length as f32;
        let mut real = [0.; N];
        let mut imag = [0.; N];
        for i in 0..length {
            real[self.reverse[i]] = (samples[i] - mean) * self.taper[i * N / length];
        }
        for stage in 1..=N.ilog2() {
            let size = 1 << stage;
            for left in (0..N).step_by(size) {
                for i in 0..size / 2 {
                    let a = left + i;
                    let b = a + size / 2;
                    let (cos, sin) = self.roots[i * (N / size)];
                    let re = real[b] * cos - imag[b] * sin;
                    let im = real[b] * sin + imag[b] * cos;
                    real[b] = real[a] - re;
                    imag[b] = imag[a] - im;
                    real[a] += re;
                    imag[a] += im;
                }
            }
        }
        for i in 0..N / 2 {
            real[i] = real[i] * real[i] + imag[i] * imag[i];
        }
        real
    }

    pub fn peak_hz(&self, power: &[f32; N], i: usize, rate: f32) -> f32 {
        let low = power[i - 1].max(1e-12).ln();
        let mid = power[i].max(1e-12).ln();
        let high = power[i + 1].max(1e-12).ln();
        let offset = (0.5 * (low - high) / (low + high - 2. * mid).min(-1e-12)).clamp(-0.5, 0.5);
        (i as f32 + offset) * rate / N as f32
    }
}

fn describe(samples: &[f32; FFT], rate: f32) -> Window {
    static SPECTRUM: OnceLock<Spectrum<FFT>> = OnceLock::new();
    let mean = samples.iter().sum::<f32>() / FFT as f32;
    let mut result = Window::default();
    for &sample in samples {
        let value = sample - mean;
        result.rms += value * value;
        result.peak = result.peak.max(value.abs());
    }
    result.rms = (result.rms / FFT as f32).sqrt();
    if result.rms < 1e-6 {
        return Window::default();
    }
    let power = SPECTRUM.get_or_init(Spectrum::new).power(samples, FFT);
    let mut total = 0.;
    let mut magnitude = [0.; FFT / 2];
    let mut dominant = 1;
    for i in 1..FFT / 2 {
        let hz = i as f32 * rate / FFT as f32;
        let energy = power[i];
        magnitude[i] = energy;
        let band = [80., 180., 400., 800., 1600., 3200., 6400.].partition_point(|&edge| hz >= edge);
        result.bands[band] += energy;
        result.brightness += energy * ((hz / 40.).max(1.).log2() / 8.).min(1.);
        total += energy;
        if (35. ..=1800.).contains(&hz) && energy > magnitude[dominant] {
            dominant = i;
        }
    }
    if total <= 1e-14 {
        return Window::default();
    }
    result.brightness /= total;
    for value in &mut result.bands {
        *value = (*value / total).sqrt();
    }
    let low = magnitude[dominant - 1].sqrt();
    let middle = magnitude[dominant].sqrt();
    let high = magnitude[(dominant + 1).min(FFT / 2 - 1)].sqrt();
    let offset = (0.5 * (low - high) / (low + high - 2. * middle).min(-1e-12)).clamp(-0.5, 0.5);
    let hz = (dominant as f32 + offset) * rate / FFT as f32;
    result.pitch = ((hz.max(32.) / 32.).log2() / 6.).clamp(0., 1.);
    result.tonality =
        ((low * low + middle * middle + high * high) / total * 1.6 - 0.22).clamp(0., 1.);
    result
}
