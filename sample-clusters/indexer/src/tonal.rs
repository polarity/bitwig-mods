use crate::sound::Spectrum;

const WINDOW: usize = 1024;
const HOP: usize = WINDOW / 2;
const MAX_SAMPLES: usize = 80_000;

// Keep this order in sync with the Java picker and database encoding.
const SCALES: [[usize; 7]; 7] = [
    [0, 2, 4, 5, 7, 9, 11], // major
    [0, 2, 3, 5, 7, 8, 10], // natural minor
    [0, 2, 3, 5, 7, 9, 10], // dorian
    [0, 1, 3, 5, 7, 8, 10], // phrygian
    [0, 2, 4, 6, 7, 9, 11], // lydian
    [0, 2, 4, 5, 7, 9, 10], // mixolydian
    [0, 1, 3, 5, 6, 8, 10], // locrian
];
const COLOR_TONES: [usize; 7] = [11, 8, 9, 1, 6, 10, 6];

pub struct Tonal {
    spectrum: &'static Spectrum<WINDOW>,
    rate: f32,
    decimation: usize,
    sum: f32,
    count: usize,
    retained: usize,
    fresh: usize,
    used: usize,
    input: [f32; WINDOW],
    totals: [f32; 12],
    bass: [f32; 12],
    first: [f32; 12],
    last: [f32; 12],
    frames: usize,
}

impl Tonal {
    pub fn new(source_rate: u32) -> Self {
        static SPECTRUM: std::sync::OnceLock<Spectrum<WINDOW>> = std::sync::OnceLock::new();
        let decimation = (source_rate as usize / 5_000).max(1);
        Self {
            spectrum: SPECTRUM.get_or_init(Spectrum::new),
            rate: source_rate as f32 / decimation as f32,
            decimation,
            sum: 0.,
            count: 0,
            retained: 0,
            fresh: 0,
            used: 0,
            input: [0.; WINDOW],
            totals: [0.; 12],
            bass: [0.; 12],
            first: [0.; 12],
            last: [0.; 12],
            frames: 0,
        }
    }

    pub fn needs_audio(&self) -> bool {
        self.used < MAX_SAMPLES
    }

    pub fn push(&mut self, data: &[f32], channels: usize) {
        if !self.needs_audio() {
            return;
        }
        // Box filtering before decimation suppresses high-frequency aliases. The
        // first channel avoids cancelling pitched material in wide stereo files.
        for &sample in data.iter().step_by(channels) {
            if sample.is_finite() {
                self.sum += sample.clamp(-4., 4.);
            }
            self.count += 1;
            if self.count != self.decimation {
                continue;
            }
            self.input[self.retained] = self.sum / self.count as f32;
            self.sum = 0.;
            self.count = 0;
            self.retained += 1;
            self.fresh += 1;
            self.used += 1;
            if self.retained == WINDOW {
                let power = self.spectrum.power(&self.input, WINDOW);
                self.observe(&power);
                self.input.copy_within(HOP.., 0);
                self.retained = HOP;
                self.fresh = 0;
            }
            if !self.needs_audio() {
                break;
            }
        }
    }

    fn observe(&mut self, power: &[f32; WINDOW]) {
        let total: f32 = power[1..WINDOW / 2].iter().sum();
        if total < 0.0001 {
            return;
        }
        let mut peaks = Vec::new();
        for i in 1..WINDOW / 2 - 1 {
            if power[i] < total * 0.012 || power[i] <= power[i - 1] || power[i] <= power[i + 1] {
                continue;
            }
            let hz = self.spectrum.peak_hz(power, i, self.rate);
            if !(32.0..=1800.).contains(&hz) {
                continue;
            }
            let midi = 69. + 12. * (hz / 440.).log2();
            if (midi - midi.round()).abs() <= 0.42 {
                peaks.push((hz, (midi.round() as i32).rem_euclid(12) as usize, power[i]));
            }
        }
        let strongest = peaks.iter().map(|peak| peak.2).fold(0., f32::max);
        if strongest < total * 0.10 {
            return;
        }
        let mut chroma = [0.; 12];
        let mut bass = None;
        for (i, &(hz, class, energy)) in peaks.iter().enumerate() {
            let overtone = peaks[..i].iter().any(|&(lower, _, level)| {
                let ratio = hz / lower;
                (2. ..=9.).contains(&ratio.round())
                    && (ratio / ratio.round() - 1.).abs() < 0.014
                    && level >= energy * 0.25
            });
            let weight = (energy / strongest).sqrt() * if overtone { 0.12 } else { 1. };
            chroma[class] += weight;
            if bass.is_none() && !overtone && energy >= strongest * 0.14 {
                bass = Some(class);
            }
        }
        let weight = chroma.iter().sum::<f32>();
        if weight <= 0. {
            return;
        }
        for (total, value) in self.totals.iter_mut().zip(&mut chroma) {
            *value /= weight;
            *total += *value;
        }
        if let Some(bass) = bass {
            self.bass[bass] += 1.;
        }
        if self.frames == 0 {
            self.first = chroma;
        }
        self.last = chroma;
        self.frames += 1;
    }

    pub fn finish(mut self) -> u8 {
        if self.retained >= 144 && (self.frames == 0 || self.fresh >= HOP / 2) {
            let power = self.spectrum.power(&self.input, self.retained);
            self.observe(&power);
        }
        if self.frames == 0 {
            return 0;
        }
        let mut order: [usize; 12] = std::array::from_fn(|i| i);
        order.sort_by(|&a, &b| self.totals[b].total_cmp(&self.totals[a]));
        let count = self.frames as f32;
        if self.totals[order[0]] >= count * 0.72 && self.totals[order[1]] <= count * 0.21 {
            return order[0] as u8 + 1;
        }
        if self.frames < 4 || self.totals[order[3]] < count * 0.035 {
            return 0;
        }
        let bass_count = self.bass.iter().sum::<f32>().max(1.);
        let mut best = (f32::NEG_INFINITY, 0);
        let mut second = f32::NEG_INFINITY;
        for root in 0..12 {
            let at = |step: usize| (root + step) % 12;
            let root_weight = self.totals[root] / count;
            let bass_weight = self.bass[root] / bass_count;
            let accents = (self.first[root] + self.last[root]) * 0.5;
            let tonic = 0.48 * root_weight + 0.28 * bass_weight + 0.24 * accents;
            if tonic < 0.13 {
                continue;
            }
            for (mode, scale) in SCALES.iter().enumerate() {
                let color = self.totals[at(COLOR_TONES[mode])] / count;
                let third = self.totals[at(scale[2])] / count;
                if color < 0.035 || third < 0.04 {
                    continue;
                }
                let coverage = scale.iter().map(|&step| self.totals[at(step)]).sum::<f32>() / count;
                let contrast = self.totals[at(7)] / count - self.totals[at(6)] / count;
                if coverage < 0.78 {
                    continue;
                }
                let score = coverage
                    + 0.53 * tonic
                    + 0.13 * color
                    + 0.04 * third
                    + 0.07 * if mode == 6 { -contrast } else { contrast };
                if score > best.0 {
                    second = best.0;
                    best = (score, 13 + root * SCALES.len() + mode);
                } else {
                    second = second.max(score);
                }
            }
        }
        if best.0 - second >= 0.035 {
            best.1 as u8
        } else {
            0
        }
    }
}
