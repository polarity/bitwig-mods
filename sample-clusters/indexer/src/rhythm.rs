const HOPS_PER_SECOND: usize = 100;
const MAX_HOPS: usize = 20 * HOPS_PER_SECOND;

#[derive(Clone, Copy, Debug, PartialEq)]
#[repr(u8)]
pub enum Form {
    Unknown = 0,
    OneShot = 1,
    Loop = 2,
}

pub struct Rhythm {
    hop_frames: usize,
    stride: usize,
    next_frame: u64,
    sum: f32,
    high: f32,
    previous: f32,
    count: usize,
    energy: Vec<[f32; 2]>,
}

impl Rhythm {
    pub fn new(rate: u32) -> Self {
        Self {
            hop_frames: (rate as usize / HOPS_PER_SECOND).max(1),
            stride: (rate as usize / 5_000).max(1),
            next_frame: 0,
            sum: 0.,
            high: 0.,
            previous: 0.,
            count: 0,
            energy: Vec::new(),
        }
    }

    pub fn needs_audio(&self) -> bool {
        self.energy.len() < MAX_HOPS
    }

    pub fn push(&mut self, data: &[f32], channels: usize, start: u64) {
        let end = start + (data.len() / channels) as u64;
        while self.next_frame < end && self.needs_audio() {
            let offset = (self.next_frame - start) as usize * channels;
            let channels = &data[offset..offset + channels];
            let mid = channels.iter().copied().sum::<f32>() / channels.len() as f32;
            let sample = if mid.is_finite() {
                mid.clamp(-4., 4.)
            } else {
                0.
            };
            self.sum += channels
                .iter()
                .copied()
                .filter(|v| v.is_finite())
                .map(|v| v.clamp(-4., 4.).powi(2))
                .sum::<f32>()
                / channels.len() as f32;
            self.high += (sample - self.previous).powi(2);
            self.previous = sample;
            self.count += 1;
            let hop = self.next_frame / self.hop_frames as u64;
            self.next_frame += self.stride as u64;
            if self.next_frame / self.hop_frames as u64 != hop {
                let count = self.count as f32;
                self.energy
                    .push([(self.sum / count).sqrt(), (self.high / count).sqrt()]);
                self.sum = 0.;
                self.high = 0.;
                self.count = 0;
            }
        }
    }

    pub fn classify(&self, seconds: f32) -> Form {
        let length = self.energy.len();
        let last_rms = (self.sum / self.count.max(1) as f32).sqrt();
        let peak = self
            .energy
            .iter()
            .map(|hop| hop[0])
            .fold(last_rms, f32::max);
        if peak < 0.00005 {
            return Form::Unknown;
        }
        if seconds < 0.86 {
            return Form::OneShot;
        }
        // Log compression catches quiet transients without handing the decision to one loud hit.
        let high_peak = self.energy.iter().map(|hop| hop[1]).fold(0., f32::max);
        let mut novelty = Vec::with_capacity(length);
        let mut previous = [0.; 2];
        for hop in &self.energy {
            let current = [
                (1. + 24. * hop[0] / peak).ln(),
                (1. + 24. * hop[1] / high_peak.max(1e-5)).ln(),
            ];
            novelty.push(
                (current[0] - previous[0]).max(0.) + 0.65 * (current[1] - previous[1]).max(0.),
            );
            previous = current;
        }
        let max_change = novelty.iter().copied().fold(0., f32::max);
        let cutoff = (max_change * 0.10).max(0.24);
        let mut hits = Vec::<(usize, f32)>::new();
        for (i, &change) in novelty.iter().enumerate() {
            if change < cutoff || self.energy[i][0] < peak * 0.045 {
                continue;
            }
            if let Some((last, strength)) = hits.last_mut().filter(|hit| i - hit.0 < 8) {
                if change > *strength {
                    *last = i;
                    *strength = change;
                }
            } else {
                hits.push((i, change));
            }
        }
        let last = hits.last().map_or(0, |event| event.0);
        if hits.len() >= 3 && last > length * 47 / 100 {
            let grid_fit = length < MAX_HOPS
                && [4, 6, 8, 12, 16, 24, 32, 48, 64]
                    .into_iter()
                    .map(|divisions| length as f32 / divisions as f32)
                    .filter(|&period| (9. ..=96.).contains(&period))
                    .any(|period| {
                        let phase = hits[0].0 as f32 % period;
                        [0., phase].into_iter().any(|offset| {
                            let tolerance = (period * 0.14).clamp(2., 4.);
                            let grid_hits = hits
                                .iter()
                                .filter(|(i, _)| {
                                    let step = (*i as f32 - offset) / period;
                                    (step - step.round()).abs() * period <= tolerance
                                })
                                .count();
                            grid_hits >= 3 && grid_hits * 5 >= hits.len() * 4
                        })
                    });
            let first_quarter = length / 4;
            let max_early = self.energy[..first_quarter]
                .iter()
                .map(|h| h[0])
                .fold(0., f32::max);
            let max_late = self.energy[length / 2..]
                .iter()
                .map(|h| h[0])
                .fold(0., f32::max);
            if max_late >= max_early * 0.32 && (grid_fit || repeats(&hits, length)) {
                return Form::Loop;
            }
        }
        let attack_isolates = hits.len() <= 1 || last < (length / 4).min(30);
        let tail = &self.energy[length * 3 / 4..];
        let tail_peak = tail.iter().map(|h| h[0]).fold(0., f32::max);
        if attack_isolates && (seconds < 1.65 || tail_peak < peak * 0.35) {
            return Form::OneShot;
        }
        Form::Unknown
    }
}

fn repeats(hits: &[(usize, f32)], length: usize) -> bool {
    if hits.len() < 5 || hits.last().unwrap().0 - hits[0].0 < length / 2 {
        return false;
    }
    let mut near_hit = vec![false; length];
    for &(hit, _) in hits {
        near_hit[hit.saturating_sub(2)..(hit + 3).min(length)].fill(true);
    }
    let chance = near_hit.iter().filter(|&&near| near).count() as f32 / length as f32;
    (15..=96.min(length / 3)).any(|period| {
        let mut trials = 0;
        let mut matched = 0;
        for &(hit, _) in hits.iter().take_while(|(hit, _)| hit + period < length) {
            trials += 1;
            matched += usize::from(near_hit[hit + period]);
        }
        matched >= 4 && matched as f32 >= trials as f32 * (chance + 0.25).max(0.65)
    })
}
