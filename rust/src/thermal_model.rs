use crate::bridge::ffi::ThermalModelResult;

/// Decimated model step. Chassis thermal time constants are minutes, so identifying
/// them from 1 s samples is ill-conditioned (a = exp(-dt/tau) ~ 0.999); 10 s steps are not.
const STEP_MS: u64 = 10_000;
const STEP_S: f64 = 10.0;
const RING: usize = 60;
const MIN_STEPS: u32 = 60;
const MIN_PRIOR_STEPS: u32 = 12;
const FORGET_STEADY: f64 = 0.996;
const FORGET_ADAPT: f64 = 0.925;
const MAX_GAP_MS: u64 = 120_000;

/// Online first-order lumped-RC chassis identification with innovation-triggered adaptive forgetting
/// and Persistent Digital Thermal Twin prior seeding (separates intrinsic chassis constants R_theta/tau
/// from extrinsic room ambient temperature T_amb across ScreenOff naps and reboots).
///
/// Physical model (battery/skin temperature as the chassis node, total system power as input):
///   C dT/dt = P - (T - Ta) / R_theta
/// Discretised at STEP_S with a = exp(-STEP_S / tau):
///   x[k+1] = a * x[k] + b * P[k] + c      (x = T - T0, b = R_theta (1-a), c = (1-a)(Ta - T0))
/// Parameters (a, b, c) are tracked with recursive least squares and an adaptive forgetting factor
/// that tightens temporarily when consistent 1-step prediction residuals indicate an environment
/// shift (e.g. external Peltier cooler attached/removed or moving between AC and hot outdoors).
/// From them: tau = -STEP_S / ln(a), R_theta = b / (1-a), Ta = T0 + c / (1-a), and the
/// sustainable power for a target chassis temperature P_sus = (T_target - Ta) / R_theta.
///
/// Everything is gated by plausibility and persistent excitation; otherwise `valid=false`
/// so the daemon never reports a number it cannot justify.
pub struct ThermalModelEstimator {
    // Step accumulation
    step_start_ms: u64,
    have_step: bool,
    step_power_sum: f64,
    step_power_n: u32,
    step_poisoned: bool,
    last_temp_c: f64,
    // Chain state + exact zero-transient LTI transition-tuple filter (eliminates 1 C EIV bias)
    have_prev: bool,
    prev_x: f64,
    have_filt: bool,
    filt_x_prev: f64,
    filt_p: f64,
    filt_x_next: f64,
    have_t0: bool,
    t0: f64,
    // RLS + environment-shift residual tracker
    theta: [f64; 3],
    cov: [[f64; 3]; 3],
    steps: u32,
    innovation_ewma: f64,
    shift_streak: u8,
    adapt_steps_remaining: u8,
    // Intrinsic Digital Thermal Twin prior (persisted across reboots & ScreenOff naps)
    prior_seeded: bool,
    prior_r_theta: f64,
    prior_tau_s: f64,
    prior_confidence: u32,
    // Excitation ring + slowly decayed persistent-excitation information bank
    ring_p: [f64; RING],
    ring_t: [f64; RING],
    ring_len: usize,
    ring_head: usize,
    info_std_p: f64,
    info_span: f64,
    // Observed sensor quantization step tracker (distinguishes 0.001 C / 0.1 C / 1.0 C sensors)
    last_distinct_temp_c: f64,
    q_step_min: f64,
    q_step_obs: u32,
    avg_power_w: f64,
}

pub fn new_thermal_model_estimator() -> Box<ThermalModelEstimator> {
    let mut m = ThermalModelEstimator {
        step_start_ms: 0,
        have_step: false,
        step_power_sum: 0.0,
        step_power_n: 0,
        step_poisoned: false,
        last_temp_c: 0.0,
        have_prev: false,
        prev_x: 0.0,
        have_filt: false,
        filt_x_prev: 0.0,
        filt_p: 0.0,
        filt_x_next: 0.0,
        have_t0: false,
        t0: 0.0,
        theta: [0.0; 3],
        cov: [[0.0; 3]; 3],
        steps: 0,
        innovation_ewma: 0.0,
        shift_streak: 0,
        adapt_steps_remaining: 0,
        prior_seeded: false,
        prior_r_theta: 0.0,
        prior_tau_s: 0.0,
        prior_confidence: 0,
        ring_p: [0.0; RING],
        ring_t: [0.0; RING],
        ring_len: 0,
        ring_head: 0,
        info_std_p: 0.0,
        info_span: 0.0,
        last_distinct_temp_c: 0.0,
        q_step_min: 1.5,
        q_step_obs: 0,
        avg_power_w: 0.0,
    };
    m.reset();
    Box::new(m)
}

fn invalid(steps: u32, avg_power_w: f64) -> ThermalModelResult {
    ThermalModelResult {
        valid: false,
        confidence: 0,
        r_theta_c_per_w: -1.0,
        tau_s: -1.0,
        ambient_c: -1.0,
        sustainable_w: -1.0,
        avg_power_w,
        headroom_w: 0.0,
        steps,
    }
}

impl ThermalModelEstimator {
    pub fn reset(&mut self) {
        self.have_step = false;
        self.step_power_sum = 0.0;
        self.step_power_n = 0;
        self.step_poisoned = false;
        self.have_prev = false;
        self.have_filt = false;
        self.filt_x_prev = 0.0;
        self.filt_p = 0.0;
        self.filt_x_next = 0.0;
        self.have_t0 = false;
        self.theta = [0.9, 0.0, 0.0];
        self.cov = [[0.0; 3]; 3];
        for (i, row) in self.cov.iter_mut().enumerate() {
            row[i] = 1.0e3;
        }
        self.steps = 0;
        self.innovation_ewma = 0.0;
        self.shift_streak = 0;
        self.adapt_steps_remaining = 0;
        self.prior_seeded = false;
        self.prior_r_theta = 0.0;
        self.prior_tau_s = 0.0;
        self.prior_confidence = 0;
        self.ring_len = 0;
        self.ring_head = 0;
        self.info_std_p = 0.0;
        self.info_span = 0.0;
        self.last_distinct_temp_c = 0.0;
        self.q_step_min = 1.5;
        self.q_step_obs = 0;
        self.avg_power_w = 0.0;
    }

    /// Seed intrinsic physical chassis constants `(R_theta, tau)` from persisted `CFTM1` state
    /// (or prior validated session) while leaving extrinsic room ambient `c` wide open to lock
    /// rapidly onto the current environment. Fail-closed on implausible values.
    pub fn seed_prior(&mut self, r_theta_c_per_w: f64, tau_s: f64, confidence: u32) -> bool {
        if !r_theta_c_per_w.is_finite()
            || !tau_s.is_finite()
            || !(1.0..=14.0).contains(&r_theta_c_per_w)
            || !(60.0..=2400.0).contains(&tau_s)
            || confidence < 50
        {
            return false;
        }
        let a0 = (-STEP_S / tau_s).exp();
        if !a0.is_finite() || a0 <= 0.0 || a0 >= 1.0 {
            return false;
        }
        let b0 = r_theta_c_per_w * (1.0 - a0);
        self.reset();
        self.prior_seeded = true;
        self.prior_r_theta = r_theta_c_per_w;
        self.prior_tau_s = tau_s;
        self.prior_confidence = confidence.clamp(50, 100);
        self.theta = [a0, b0, 0.0];
        // Strictly PSD Bayesian prior: tightly lock validated intrinsic (a, b) while leaving
        // extrinsic room ambient intercept c >8000x looser so room temperature changes on coarse
        // 1 C integer sensors are absorbed cleanly by T_amb rather than corrupting (R_theta, tau).
        self.cov = [[0.0; 3]; 3];
        self.cov[0][0] = 5.0e-6;
        self.cov[1][1] = 2.5e-4;
        self.cov[2][2] = 2.0;
        true
    }

    fn quantization_step_est(&self) -> f64 {
        if self.q_step_obs >= 2 {
            self.q_step_min.clamp(0.01, 1.5)
        } else {
            0.10
        }
    }

    fn ring_excitation(&self) -> (f64, f64) {
        if self.ring_len == 0 {
            return (0.0, 0.0);
        }
        let n = self.ring_len as f64;
        let mean_p = self.ring_p[..self.ring_len].iter().sum::<f64>() / n;
        let var_p = self.ring_p[..self.ring_len]
            .iter()
            .map(|v| (v - mean_p) * (v - mean_p))
            .sum::<f64>()
            / n;
        let std_p = var_p.sqrt();
        let (mut tmin, mut tmax) = (f64::MAX, f64::MIN);
        for &t in &self.ring_t[..self.ring_len] {
            tmin = tmin.min(t);
            tmax = tmax.max(t);
        }
        let span = if tmax >= tmin { tmax - tmin } else { 0.0 };
        (std_p, span)
    }

    /// `power_w` must be total system power while discharging; pass a negative/NaN value when
    /// charging or unknown (the current step is then discarded, never fabricated).
    pub fn push_sample(
        &mut self,
        ts_ms: u64,
        temp_c: f64,
        power_w: f64,
        target_c: f64,
    ) -> ThermalModelResult {
        if !temp_c.is_finite() || temp_c <= 0.0 || temp_c > 100.0 {
            return self.snapshot(target_c);
        }
        if self.have_step
            && (ts_ms <= self.step_start_ms
                || ts_ms.saturating_sub(self.step_start_ms) > MAX_GAP_MS)
        {
            // Across a ScreenOff nap (> 120s), preserve validated intrinsic chassis physics (R_theta, tau)
            // as a Bayesian prior while breaking the stale time-series chain and re-opening T_amb.
            let snap_before_gap = self.snapshot(target_c);
            let carry_prior = if snap_before_gap.valid && snap_before_gap.confidence >= 55 {
                Some((
                    snap_before_gap.r_theta_c_per_w,
                    snap_before_gap.tau_s,
                    snap_before_gap.confidence,
                ))
            } else if self.prior_seeded {
                Some((self.prior_r_theta, self.prior_tau_s, self.prior_confidence))
            } else {
                None
            };
            if let Some((r_prior, tau_prior, conf_prior)) = carry_prior {
                if !self.seed_prior(r_prior, tau_prior, conf_prior) {
                    self.reset();
                }
            } else {
                self.reset();
            }
        }
        if !self.have_step {
            self.have_step = true;
            self.step_start_ms = ts_ms;
            self.step_power_sum = 0.0;
            self.step_power_n = 0;
            self.step_poisoned = false;
        }
        self.last_temp_c = temp_c;
        if power_w.is_finite() && (0.0..=30.0).contains(&power_w) {
            self.step_power_sum += power_w;
            self.step_power_n += 1;
        } else {
            self.step_poisoned = true;
        }

        if ts_ms.saturating_sub(self.step_start_ms) >= STEP_MS {
            self.close_step(ts_ms);
        }
        self.snapshot(target_c)
    }

    fn close_step(&mut self, ts_ms: u64) {
        let poisoned = self.step_poisoned || self.step_power_n == 0;
        let p = if self.step_power_n > 0 {
            self.step_power_sum / f64::from(self.step_power_n)
        } else {
            0.0
        };
        let raw_temp = self.last_temp_c;
        self.step_start_ms = ts_ms;
        self.step_power_sum = 0.0;
        self.step_power_n = 0;
        self.step_poisoned = false;

        if poisoned {
            // Break the regression chain: never bridge across charging/unknown power.
            self.have_prev = false;
            self.have_filt = false;
            return;
        }
        if !self.have_t0 {
            self.have_t0 = true;
            self.t0 = raw_temp;
            if self.prior_seeded && self.theta[0] > 0.0 && self.theta[0] < 1.0 {
                let one_minus_a = 1.0 - self.theta[0];
                let est_ta = (raw_temp - p * self.prior_r_theta).clamp(15.0, 38.0);
                self.theta[2] = one_minus_a * (est_ta - raw_temp);
            }
        }
        if self.last_distinct_temp_c <= 0.0 {
            self.last_distinct_temp_c = raw_temp;
        } else {
            let delta = (raw_temp - self.last_distinct_temp_c).abs();
            if delta >= 0.005 {
                if self.q_step_obs == 0 {
                    self.q_step_min = delta;
                } else {
                    self.q_step_min = self.q_step_min.min(delta);
                }
                self.q_step_obs = self.q_step_obs.saturating_add(1);
                self.last_distinct_temp_c = raw_temp;
            }
        }
        let x_raw = raw_temp - self.t0;
        self.avg_power_w = if self.steps == 0 && !self.have_prev {
            p
        } else {
            self.avg_power_w + 0.05 * (p - self.avg_power_w)
        };

        if self.have_prev {
            // Exact zero-transient LTI filter on the full transition tuple (x_prev, p, x_next),
            // activated ONLY when coarse sensor quantization (>= 0.45 C, e.g. 1 C integer battery
            // without fine board/skin fusion) is observed. Eliminates 1 C errors-in-variables
            // attenuation bias while preserving zero-lag tracking on fine 0.1 C / 0.001 C sensors.
            const FILT_ALPHA: f64 = 0.40;
            let coarse_sensor = self.q_step_obs >= 1 && self.q_step_min >= 0.45;
            if coarse_sensor {
                if !self.have_filt {
                    self.have_filt = true;
                    self.filt_x_prev = self.prev_x;
                    self.filt_p = p;
                    self.filt_x_next = x_raw;
                } else {
                    self.filt_x_prev += FILT_ALPHA * (self.prev_x - self.filt_x_prev);
                    self.filt_p += FILT_ALPHA * (p - self.filt_p);
                    self.filt_x_next += FILT_ALPHA * (x_raw - self.filt_x_next);
                }
                self.rls_update(self.filt_x_prev, self.filt_p, self.filt_x_next);
            } else {
                self.have_filt = false;
                self.rls_update(self.prev_x, p, x_raw);
            }
            self.steps += 1;
            self.ring_p[self.ring_head] = p;
            self.ring_t[self.ring_head] = raw_temp;
            self.ring_head = (self.ring_head + 1) % RING;
            if self.ring_len < RING {
                self.ring_len += 1;
            }
            if self.ring_len >= 12 {
                let (win_std_p, win_span) = self.ring_excitation();
                let adapting = self.shift_streak >= 4 || self.adapt_steps_remaining > 0;
                // Fail-closed flatline guard: if temperature is completely frozen (< 0.05 C span)
                // across the entire 10-minute ring despite power swings large enough to cross the
                // sensor's quantization step, flush stale historical excitation quickly.
                let q_est = self.quantization_step_est();
                let flatline_std_p_thresh = if q_est >= 0.45 { 1.10 } else { 0.35 };
                let flatlined =
                    self.ring_len >= RING && win_span < 0.05 && win_std_p >= flatline_std_p_thresh;
                let info_decay = if flatlined {
                    0.88
                } else if adapting {
                    0.975
                } else {
                    0.997
                };
                self.info_std_p = (self.info_std_p * info_decay).max(win_std_p);
                self.info_span = (self.info_span * info_decay).max(win_span);
            }
        }
        self.have_prev = true;
        self.prev_x = x_raw;
    }

    fn rls_update(&mut self, x_prev: f64, p_prev: f64, x_next: f64) {
        let phi = [x_prev, p_prev, 1.0];
        let pred = self
            .theta
            .iter()
            .zip(phi.iter())
            .map(|(a, b)| a * b)
            .sum::<f64>();
        let err = x_next - pred;
        let q_est = self.quantization_step_est();
        let shift_thresh = 0.22_f64.max(0.45 * q_est);
        let clear_thresh = 0.10_f64.max(0.22 * q_est);
        if self.steps >= 12 && err.is_finite() {
            self.innovation_ewma = 0.75 * self.innovation_ewma + 0.25 * err;
            if self.innovation_ewma.abs() > shift_thresh {
                self.shift_streak = self.shift_streak.saturating_add(1);
                // On initial regime-shift detection (e.g. external cooler attached or moving outdoors),
                // inject physically scaled diagonal covariance (dominantly into ambient intercept c)
                // and hold FORGET_ADAPT for 60 steps (~10 min) to cleanly flush pre-shift memory.
                if self.shift_streak == 4 {
                    // Add strictly PSD diagonal matrix D (NEVER clamp a diagonal below its current
                    // value while off-diagonals exist, which breaks positive-definiteness!).
                    self.cov[0][0] += 0.0003;
                    self.cov[1][1] += 0.008;
                    self.cov[2][2] += 0.40;
                    self.adapt_steps_remaining = 60;
                    self.have_filt = false;
                }
            } else if self.innovation_ewma.abs() <= clear_thresh {
                self.shift_streak = 0;
            }
        }
        let cov_trace = self.cov[0][0] + self.cov[1][1] + self.cov[2][2];
        let adapting = self.shift_streak >= 4 || self.adapt_steps_remaining > 0;
        if self.adapt_steps_remaining > 0 {
            self.adapt_steps_remaining -= 1;
        }
        let lambda = if adapting && cov_trace < 250.0 {
            FORGET_ADAPT
        } else {
            FORGET_STEADY
        };

        // k = P phi / (lambda + phi' P phi)
        let mut p_phi = [0.0; 3];
        for i in 0..3 {
            for j in 0..3 {
                p_phi[i] += self.cov[i][j] * phi[j];
            }
        }
        let denom = lambda
            + phi
                .iter()
                .zip(p_phi.iter())
                .map(|(a, b)| a * b)
                .sum::<f64>();
        if !denom.is_finite() || denom <= 1e-12 {
            return;
        }
        let mut k = [0.0; 3];
        for i in 0..3 {
            k[i] = p_phi[i] / denom;
            self.theta[i] += k[i] * err;
        }
        // Joseph-stabilized symmetric PSD update:
        //   P_new = ((I - k phi') P (I - k phi')' + lambda * k k') / lambda
        let mut a_mat = [[0.0; 3]; 3];
        for i in 0..3 {
            for j in 0..3 {
                a_mat[i][j] = (if i == j { 1.0 } else { 0.0 }) - k[i] * phi[j];
            }
        }
        let mut ap = [[0.0; 3]; 3];
        for i in 0..3 {
            for j in 0..3 {
                let mut s = 0.0;
                for m in 0..3 {
                    s += a_mat[i][m] * self.cov[m][j];
                }
                ap[i][j] = s;
            }
        }
        let mut next_cov = [[0.0; 3]; 3];
        for i in 0..3 {
            for j in 0..3 {
                let mut s = lambda * k[i] * k[j];
                for m in 0..3 {
                    s += ap[i][m] * a_mat[j][m];
                }
                next_cov[i][j] = s / lambda;
            }
        }
        // Enforce exact floating-point symmetry
        for i in 0..3 {
            for j in (i + 1)..3 {
                let sym = 0.5 * (next_cov[i][j] + next_cov[j][i]);
                next_cov[i][j] = sym;
                next_cov[j][i] = sym;
            }
        }
        self.cov = next_cov;
        // Wind-up & PSD guard: re-arm if any diagonal becomes non-positive, non-finite, or blows up.
        if self
            .cov
            .iter()
            .enumerate()
            .any(|(i, row)| !row[i].is_finite() || row[i] <= 0.0 || row[i] > 1.0e7)
        {
            self.reset();
        }
    }

    fn snapshot(&self, target_c: f64) -> ThermalModelResult {
        let min_steps = if self.prior_seeded {
            MIN_PRIOR_STEPS
        } else {
            MIN_STEPS
        };
        if self.steps < min_steps || self.ring_len < min_steps as usize {
            return invalid(self.steps, self.avg_power_w);
        }
        // Persistent-excitation gates combining recent 10-minute window with slowly decayed
        // historical excitation bank (eliminates steady-state "success penalty" when the
        // controller holds chassis temperature flat at target during long gaming sessions).
        let (win_std_p, win_span) = self.ring_excitation();
        let eff_std_p = win_std_p.max(self.info_std_p);
        let eff_span = win_span.max(self.info_span);
        let q_est = self.quantization_step_est();
        let flatline_std_p_thresh = if q_est >= 0.45 { 1.10 } else { 0.35 };
        let flatlined =
            self.ring_len >= RING && win_span < 0.05 && win_std_p >= flatline_std_p_thresh;
        if flatlined {
            return invalid(self.steps, self.avg_power_w);
        }
        let live_excited = eff_std_p >= 0.25 && eff_span >= 0.8;
        if !live_excited && !self.prior_seeded {
            return invalid(self.steps, self.avg_power_w);
        }

        let [a, b, c] = self.theta;
        if !(a.is_finite() && b.is_finite() && c.is_finite()) || a <= 0.0 || a >= 1.0 {
            return invalid(self.steps, self.avg_power_w);
        }
        let one_minus_a = 1.0 - a;
        let tau = -STEP_S / a.ln();
        let r_theta = b / one_minus_a;
        let ambient = self.t0 + c / one_minus_a;
        // Smartphone physical envelope: R_theta spans ~2.5 C/W (Peltier/vapor-chamber) to ~13 C/W
        // (thick case), tau <= 1500s (25 min). Simultaneous cold ambient + high R_theta / inflated
        // tau is a collinearity artifact under narrow power excitation (real coolers LOWER R_theta).
        if !(60.0..=1500.0).contains(&tau)
            || !(1.0..=14.0).contains(&r_theta)
            || !(5.0..=45.0).contains(&ambient)
            || (ambient < 16.0 && r_theta > 10.5)
            || (tau > 1100.0 && r_theta > 9.5 && ambient < 23.0)
        {
            return invalid(self.steps, self.avg_power_w);
        }
        if self.prior_seeded && !live_excited {
            let r_lo = self.prior_r_theta * 0.65;
            let r_hi = self.prior_r_theta * 1.45;
            let tau_lo = self.prior_tau_s * 0.55;
            let tau_hi = self.prior_tau_s * 1.75;
            if !(r_lo..=r_hi).contains(&r_theta) || !(tau_lo..=tau_hi).contains(&tau) {
                return invalid(self.steps, self.avg_power_w);
            }
        }

        let damp_floor = 0.12_f64.max(0.25 * q_est);
        let residual_damp = if self.shift_streak >= 6 {
            (1.0 - (self.innovation_ewma.abs() - damp_floor).max(0.0) / 0.55).clamp(0.15, 1.0)
        } else {
            1.0
        };
        let step_factor = (f64::from(self.steps) / 140.0).min(1.0);
        let p_factor = (eff_std_p / 0.85).min(1.0);
        // Coarse integer sensors (q_est ~ 1.0 C) truncate up to 0.5 C at each end of the range;
        // add a bounded quantization allowance only once genuine span >= 0.8 C is observed.
        let span_adj = eff_span + 0.35 * q_est.min(1.0);
        let t_factor = (span_adj / 2.6).min(1.0);
        let live_conf = step_factor * p_factor * t_factor * residual_damp * 100.0;
        let prior_conf = if self.prior_seeded {
            let warm_ramp = (f64::from(self.steps) / 24.0).clamp(0.0, 1.0);
            let prior_cap = f64::from(self.prior_confidence.min(72));
            prior_cap * warm_ramp * residual_damp
        } else {
            0.0
        };
        let conf = live_conf.max(prior_conf);
        let sustainable = if target_c.is_finite() {
            ((target_c - ambient) / r_theta).max(0.0)
        } else {
            -1.0
        };
        ThermalModelResult {
            valid: true,
            confidence: conf.round().clamp(1.0, 100.0) as u32,
            r_theta_c_per_w: r_theta,
            tau_s: tau,
            ambient_c: ambient,
            sustainable_w: sustainable,
            avg_power_w: self.avg_power_w,
            headroom_w: if sustainable >= 0.0 {
                sustainable - self.avg_power_w
            } else {
                0.0
            },
            steps: self.steps,
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// Deterministic LCG so tests need no RNG crate.
    struct Lcg(u64);
    impl Lcg {
        fn next(&mut self) -> f64 {
            self.0 = self.0.wrapping_mul(6364136223846793005).wrapping_add(1442695040888963407);
            ((self.0 >> 33) as f64) / ((1u64 << 31) as f64)
        }
    }

    fn simulate(r: f64, tau: f64, ta: f64, minutes: u64, quantum: f64) -> ThermalModelResult {
        let mut est = new_thermal_model_estimator();
        let mut rng = Lcg(7);
        let c = tau / r;
        let mut t = ta + 4.0;
        let mut p = 2.0;
        let mut last = invalid(0, 0.0);
        for sec in 0..(minutes * 60) {
            if sec % 45 == 0 {
                // Bursty real-world power: 0.6 .. 6.5 W in ~45 s dwells.
                p = 0.6 + rng.next() * 5.9;
            }
            t += (p - (t - ta) / r) / c; // 1 s Euler step
            let measured = (t / quantum).round() * quantum;
            last = est.push_sample(1_000 + sec * 1_000, measured, p, 38.0);
        }
        last
    }

    #[test]
    fn recovers_rc_parameters_with_sensor_quantisation() {
        let res = simulate(6.0, 500.0, 28.0, 60, 0.1);
        assert!(res.valid, "model should be valid after 60 min of excitation");
        assert!(
            (res.r_theta_c_per_w - 6.0).abs() / 6.0 < 0.10,
            "R={} tau={} Ta={} steps={}",
            res.r_theta_c_per_w,
            res.tau_s,
            res.ambient_c,
            res.steps
        );
        assert!((res.tau_s - 500.0).abs() / 500.0 < 0.15, "tau={}", res.tau_s);
        // Sustainable power for 38 C must match the analytic (38-28)/6.
        assert!((res.sustainable_w - 10.0 / 6.0).abs() < 0.3, "Psus={}", res.sustainable_w);
        assert!(res.confidence >= 40);
    }

    #[test]
    fn adapts_to_sudden_cooler_attach_and_ambient_shift() {
        let mut est = new_thermal_model_estimator();
        let mut rng = Lcg(19);
        let mut t = 34.0;
        let mut p = 2.5;
        let mut before = invalid(0, 0.0);
        let mut after = invalid(0, 0.0);

        // Phase 1: 30 min in warm room (R=6.0 C/W, tau=480 s, Ta=30.0 C) -> Psus ~ 1.33 W
        for sec in 0..(30 * 60) {
            if sec % 40 == 0 {
                p = 0.8 + rng.next() * 5.2;
            }
            let c = 480.0 / 6.0;
            t += (p - (t - 30.0) / 6.0) / c;
            let measured = (t / 0.1).round() * 0.1;
            before = est.push_sample(1_000 + sec * 1_000, measured, p, 38.0);
        }
        assert!(before.valid);
        assert!(
            (before.ambient_c - 30.0).abs() < 2.5,
            "before Ta={}",
            before.ambient_c
        );

        // Phase 2: External Peltier cooler attached (R=3.5 C/W, tau=300 s, Ta=18.0 C) -> Psus ~ 5.7 W
        for sec in (30 * 60)..(55 * 60) {
            if sec % 40 == 0 {
                p = 1.0 + rng.next() * 6.0;
            }
            let c = 300.0 / 3.5;
            t += (p - (t - 18.0) / 3.5) / c;
            let measured = (t / 0.1).round() * 0.1;
            after = est.push_sample(1_000 + sec * 1_000, measured, p, 38.0);
        }
        assert!(after.valid, "model must stay valid after cooler attach");
        assert!(
            after.ambient_c < before.ambient_c - 6.0,
            "ambient should drop significantly after cooler attach: before={} after={}",
            before.ambient_c,
            after.ambient_c
        );
        assert!(
            after.sustainable_w > before.sustainable_w + 2.0,
            "sustainable power should rise sharply with cooler: before={} after={}",
            before.sustainable_w,
            after.sustainable_w
        );
    }

    #[test]
    fn refuses_to_report_without_excitation() {
        let mut est = new_thermal_model_estimator();
        let mut last = invalid(0, 0.0);
        for sec in 0..3600u64 {
            last = est.push_sample(1_000 + sec * 1_000, 36.0, 2.0, 38.0);
        }
        assert!(!last.valid);
        assert_eq!(last.confidence, 0);
        assert!(last.sustainable_w < 0.0);
    }

    #[test]
    fn charging_never_pollutes_the_fit_and_gap_resets() {
        let mut est = new_thermal_model_estimator();
        let mut last = invalid(0, 0.0);
        for sec in 0..1800u64 {
            // Power unknown/charging the whole time: no steps may ever be accepted.
            last = est.push_sample(1_000 + sec * 1_000, 35.0 + (sec as f64) * 0.001, -1.0, 38.0);
        }
        assert_eq!(last.steps, 0);
        assert!(!last.valid);
        // A >120 s gap resets accumulated state.
        let after = est.push_sample(10_000_000, 35.0, 2.0, 38.0);
        assert_eq!(after.steps, 0);
    }

    #[test]
    fn rejects_garbage_inputs() {
        let mut est = new_thermal_model_estimator();
        let r = est.push_sample(1_000, f64::NAN, 2.0, 38.0);
        assert!(!r.valid);
        let r = est.push_sample(2_000, 500.0, 2.0, 38.0);
        assert!(!r.valid);
    }

    #[test]
    fn adapts_to_tropical_ambient_shift_without_r_theta_explosion() {
        let mut est = new_thermal_model_estimator();
        let mut t: f64 = 30.0;
        let mut last = invalid(0, 0.0);

        // Phase 1: 18 min indoor AC room (Ta=26 C, R=5.5 C/W, tau=180 s)
        for sec in 0..1080u64 {
            let p = if (sec / 60) % 2 == 0 { 3.6 } else { 1.1 };
            let c = 180.0 / 5.5;
            t += (p - (t - 26.0) / 5.5) / c;
            let measured = (t / 0.1).round() * 0.1;
            last = est.push_sample(1_000 + sec * 1_000, measured, p, 38.0);
        }
        assert!(last.valid);
        assert!((last.ambient_c - 26.0).abs() < 2.0, "phase1 Ta={}", last.ambient_c);

        // Phase 2: 13 min tropical outdoor ambient (Ta=34 C, R=5.5 C/W, tau=180 s)
        for sec in 1080..1860u64 {
            let p = if ((sec - 1080) / 90) % 2 == 0 { 2.4 } else { 0.7 };
            let c = 180.0 / 5.5;
            t += (p - (t - 34.0) / 5.5) / c;
            let measured = (t / 0.1).round() * 0.1;
            last = est.push_sample(1_000 + sec * 1_000, measured, p, 38.0);
        }
        assert!(last.valid, "model must stay valid after tropical ambient shift");
        assert!(
            last.ambient_c > 31.5 && last.ambient_c < 36.5,
            "ambient_c must track 34 C tropical shift, got Ta={} R={}",
            last.ambient_c,
            last.r_theta_c_per_w
        );
        assert!(
            last.r_theta_c_per_w > 3.5 && last.r_theta_c_per_w < 8.0,
            "R_theta must remain physical (~5.5 C/W) without explosion, got R={}",
            last.r_theta_c_per_w
        );

        // Phase 3: 10 min sudden Peltier cooler attach (Ta=16 C, R=3.2 C/W, tau=112 s)
        for sec in 1860..2460u64 {
            let p = if ((sec - 1860) / 60) % 2 == 0 { 5.6 } else { 2.8 };
            let c = 112.0 / 3.2;
            t += (p - (t - 16.0) / 3.2) / c;
            let measured = (t / 0.1).round() * 0.1;
            last = est.push_sample(1_000 + sec * 1_000, measured, p, 38.0);
        }
        assert!(
            last.valid,
            "model must remain valid after Phase 3 Peltier cooler attach (steps={} theta={:?} cov_diag=[{},{},{}])",
            last.steps, est.theta, est.cov[0][0], est.cov[1][1], est.cov[2][2]
        );
        assert!(
            last.ambient_c < 22.0,
            "ambient_c must drop sharply on Peltier cooler, got Ta={} R={}",
            last.ambient_c,
            last.r_theta_c_per_w
        );
        assert!(
            last.sustainable_w > 5.0,
            "sustainable_w must surge on Peltier cooler, got Psus={}",
            last.sustainable_w
        );
    }

    #[test]
    fn recovers_and_activates_closed_loop_on_1c_integer_battery_steady_gaming() {
        // Reproduces real PARROTPRO field dump:
        //  - Battery thermal zone quantized strictly to 1.0 C integers (no decimals).
        //  - Phone starts idle at 32 C, enters 15 min heavy gaming warming to ~41 C,
        //    then holds steady around 40..41 C for another 15 min under thermal pacing.
        //  - Model MUST stay valid AND clear confidence >= 45 (no steady-state "success penalty").
        let mut est = new_thermal_model_estimator();
        let mut t: f64 = 32.0;
        let mut last = invalid(0, 0.0);
        let r_true = 4.6;
        let tau_true = 414.0;
        let ta_true = 27.5;
        let c_true = tau_true / r_true;

        for sec in 0..1800u64 {
            let p = if sec < 120 {
                1.0
            } else if sec < 600 {
                if (sec / 45) % 2 == 0 { 4.2 } else { 2.4 }
            } else {
                // Steady-state gaming held near 40..41 C (mild ±0.55 W variation)
                if (sec / 40) % 2 == 0 { 3.35 } else { 2.25 }
            };
            t += (p - (t - ta_true) / r_true) / c_true;
            // Strict 1.0 C integer quantization (matching thermal_zone52 on PARROTPRO)
            let measured = t.round();
            last = est.push_sample(1_000 + sec * 1_000, measured, p, 38.0);
        }
        assert!(
            last.valid,
            "1 C integer battery sensor must produce a valid model (steps={})",
            last.steps
        );
        assert!(
            last.confidence >= 50,
            "1 C steady-state gaming must exceed confidence >= 45 gate (got conf={}, q_step={})",
            last.confidence,
            est.quantization_step_est()
        );
        assert!(
            est.quantization_step_est() >= 0.9,
            "expected detected quantization step ~1.0 C, got {}",
            est.quantization_step_est()
        );
        assert!(
            (last.ambient_c - ta_true).abs() < 4.5 && last.r_theta_c_per_w > 2.5 && last.r_theta_c_per_w < 8.5,
            "1 C integer fit should remain physically reasonable: Ta={} R={} tau={}",
            last.ambient_c,
            last.r_theta_c_per_w,
            last.tau_s
        );
    }

    #[test]
    fn fails_closed_on_flatlined_battery_sensor_from_boot_and_mid_session() {
        // Case A: Sensor flatlined at 38.0 C from boot despite large power swings -> never valid.
        let mut est_boot = new_thermal_model_estimator();
        let mut last = invalid(0, 0.0);
        for sec in 0..1200u64 {
            let p = if (sec / 45) % 2 == 0 { 4.5 } else { 1.0 };
            last = est_boot.push_sample(1_000 + sec * 1_000, 38.0, p, 38.0);
        }
        assert!(
            !last.valid && last.confidence == 0,
            "flatlined sensor from boot must remain fail-closed (valid={} conf={})",
            last.valid,
            last.confidence
        );

        // Case B: Healthy warmup reaches valid + confidence >= 50, then sensor suddenly freezes
        // at 40.0 C while power keeps swinging -> information bank must decay and fail closed.
        let mut est = new_thermal_model_estimator();
        let mut t: f64 = 32.0;
        let r_true = 4.6;
        let tau_true = 300.0;
        let ta_true = 27.0;
        let c_true = tau_true / r_true;
        let mut warmed = invalid(0, 0.0);
        for sec in 0..900u64 {
            let p = if (sec / 45) % 2 == 0 { 4.4 } else { 1.6 };
            t += (p - (t - ta_true) / r_true) / c_true;
            warmed = est.push_sample(1_000 + sec * 1_000, t.round(), p, 38.0);
        }
        assert!(warmed.valid && warmed.confidence >= 45);

        let frozen_temp = t.round();
        let mut after_freeze = warmed;
        for sec in 900..1900u64 {
            let p = if (sec / 45) % 2 == 0 { 4.8 } else { 1.2 };
            after_freeze = est.push_sample(1_000 + sec * 1_000, frozen_temp, p, 38.0);
        }
        assert!(
            !after_freeze.valid && after_freeze.confidence == 0,
            "mid-session flatlined sensor must fail closed after info-bank decay (valid={} conf={})",
            after_freeze.valid,
            after_freeze.confidence
        );
    }

    #[test]
    fn handles_1c_integer_boundary_jitter_without_false_valid_or_divergence() {
        // Case A: Uncorrelated 1 C integer boundary chatter (39 <-> 40 every 10s step) under
        // independent power wave must NEVER produce a false high-confidence closed-loop lock.
        let mut est_uncorr = new_thermal_model_estimator();
        let mut last = invalid(0, 0.0);
        for sec in 0..1200u64 {
            let p = if (sec / 70) % 2 == 0 { 3.8 } else { 1.4 };
            let jitter_t = if (sec / 10) % 2 == 0 { 39.0 } else { 40.0 };
            last = est_uncorr.push_sample(1_000 + sec * 1_000, jitter_t, p, 38.0);
        }
        assert!(
            !last.valid || last.confidence < 45,
            "uncorrelated 1 C boundary chatter must not activate closed-loop (valid={} conf={} R={} tau={})",
            last.valid,
            last.confidence,
            last.r_theta_c_per_w,
            last.tau_s
        );

        // Case B: Genuine RC warmup followed by steady hovering directly across the 39.5 C
        // rounding boundary (producing 39 <-> 40 integer toggles) stays finite, stable, and valid.
        let mut est = new_thermal_model_estimator();
        let r_true = 5.0;
        let tau_true = 240.0;
        let ta_true = 26.5;
        let c_true = tau_true / r_true;
        let mut t: f64 = 31.0;
        for sec in 0..1500u64 {
            let p = if sec < 600 {
                if (sec / 50) % 2 == 0 { 4.2 } else { 1.4 }
            } else {
                // Equilibrium right at 26.5 + 2.6 * 5.0 = 39.5 C -> toggles 39 <-> 40
                if (sec / 25) % 2 == 0 { 3.1 } else { 2.1 }
            };
            t += (p - (t - ta_true) / r_true) / c_true;
            last = est.push_sample(1_000 + sec * 1_000, t.round(), p, 38.0);
        }
        assert!(
            last.valid && last.confidence >= 45,
            "real physics hovering on 39.5 C rounding boundary must stay valid (valid={} conf={})",
            last.valid,
            last.confidence
        );
        assert!(
            last.ambient_c.is_finite()
                && last.r_theta_c_per_w.is_finite()
                && last.tau_s.is_finite()
                && est.cov.iter().all(|row| row.iter().all(|v| v.is_finite())),
            "state must remain strictly finite under 1 C boundary jitter"
        );
    }

    #[test]
    fn handles_coarse_to_fine_precision_transition_and_extreme_spikes() {
        let mut est = new_thermal_model_estimator();
        let r_true = 5.2;
        let tau_true = 210.0;
        let ta_true = 26.0;
        let c_true = tau_true / r_true;
        let mut t: f64 = 31.0;
        let mut last = invalid(0, 0.0);

        // Phase 1 (0..600s): Pure 1 C integer steps
        for sec in 0..600u64 {
            let p = if (sec / 45) % 2 == 0 { 4.0 } else { 1.3 };
            t += (p - (t - ta_true) / r_true) / c_true;
            last = est.push_sample(1_000 + sec * 1_000, t.round(), p, 38.0);
        }
        assert!(est.quantization_step_est() >= 0.9);

        // Phase 2 (600..1000s): Transition to fine 0.001 C fused precision
        for sec in 600..1000u64 {
            let p = if (sec / 45) % 2 == 0 { 3.8 } else { 1.5 };
            t += (p - (t - ta_true) / r_true) / c_true;
            let fine = (t * 1000.0).round() / 1000.0;
            last = est.push_sample(1_000 + sec * 1_000, fine, p, 38.0);
        }
        assert!(
            est.quantization_step_est() < 0.35,
            "q_step_est must adapt downward on coarse->fine transition, got {}",
            est.quantization_step_est()
        );
        assert!(last.valid && last.confidence >= 45);

        // Phase 3: Inject extreme power/temperature spikes and invalid garbage samples
        let spike_cases = [
            (1_001_000, 38.5, 29.5),      // extreme valid power burst
            (1_002_000, 99.0, 29.0),      // extreme valid temp spike
            (1_003_000, f64::NAN, 4.0),   // NaN temp
            (1_004_000, -5.0, 4.0),       // negative temp
            (1_005_000, 150.0, 4.0),      // > 100 C temp
            (1_006_000, 40.0, 999.0),     // out-of-range power (poisons step)
            (1_007_000, 40.0, f64::INFINITY),
        ];
        for (ts, tc, pw) in spike_cases {
            let r = est.push_sample(ts, tc, pw, 38.0);
            assert!(r.avg_power_w.is_finite());
            if r.valid {
                assert!(r.r_theta_c_per_w.is_finite() && (1.0..=14.0).contains(&r.r_theta_c_per_w));
                assert!(r.tau_s.is_finite() && (60.0..=3600.0).contains(&r.tau_s));
                assert!(r.ambient_c.is_finite() && (5.0..=45.0).contains(&r.ambient_c));
            }
        }

        // Phase 4: Clean physical recovery after spikes
        for sec in 1010..1500u64 {
            let p = if (sec / 45) % 2 == 0 { 3.9 } else { 1.4 };
            t += (p - (t - ta_true) / r_true) / c_true;
            let fine = (t * 1000.0).round() / 1000.0;
            last = est.push_sample(1_000 + sec * 1_000, fine, p, 38.0);
        }
        assert!(
            last.valid && last.r_theta_c_per_w.is_finite() && last.ambient_c.is_finite(),
            "estimator must recover cleanly after extreme spikes (valid={} steps={})",
            last.valid,
            last.steps
        );
    }

    #[test]
    fn rejects_cold_ambient_high_r_theta_collinearity_drift() {
        let mut est = new_thermal_model_estimator();
        est.steps = 120;
        est.ring_len = RING;
        est.info_std_p = 0.6;
        est.info_span = 2.0;
        est.t0 = 35.0;
        est.avg_power_w = 1.3;
        // Synthesize a = exp(-10 / 1850) ~ 0.99461, R_theta = 17.06 C/W, Ta = 11.89 C
        let a = (-STEP_S / 1850.0).exp();
        let one_minus_a = 1.0 - a;
        est.theta = [a, 17.06 * one_minus_a, (11.89 - est.t0) * one_minus_a];
        let snap = est.snapshot(38.0);
        assert!(!snap.valid, "collinearity drift (R=17.06, Ta=11.89) must fail closed");

        // Also reject moderate R=12.0 combined with cold Ta=12.0 (physically impossible)
        est.theta = [a, 12.0 * one_minus_a, (12.0 - est.t0) * one_minus_a];
        assert!(!est.snapshot(38.0).valid);

        // Reject PARROTPRO 6.9h multi-hour drift (tau=1627s, R=10.09, Ta=21.7)
        let a_drift = (-STEP_S / 1627.0).exp();
        let oma_drift = 1.0 - a_drift;
        est.theta = [a_drift, 10.09 * oma_drift, (21.7 - est.t0) * oma_drift];
        assert!(!est.snapshot(38.0).valid, "inflated tau=1627s drift must fail closed");

        // Genuine Peltier cooler (R=3.5, Ta=14.0) MUST remain valid
        let a_cool = (-STEP_S / 240.0).exp();
        let oma_cool = 1.0 - a_cool;
        est.theta = [a_cool, 3.5 * oma_cool, (14.0 - est.t0) * oma_cool];
        let peltier = est.snapshot(38.0);
        assert!(peltier.valid, "real Peltier cooler (R=3.5, Ta=14.0) must stay valid");
    }

    #[test]
    fn seeded_prior_eliminates_reboot_amnesia_and_locks_ambient_quickly() {
        let mut est = new_thermal_model_estimator();
        assert!(!est.seed_prior(0.3, 400.0, 75), "implausible low R_theta must fail closed");
        assert!(!est.seed_prior(20.0, 400.0, 75), "implausible high R_theta must fail closed");
        assert!(!est.seed_prior(5.3, 425.0, 30), "low confidence prior must fail closed");
        assert!(est.seed_prior(5.3, 425.0, 75));

        // Simulate a fresh post-reboot session in a NEW ambient room (30.0 C instead of 26.5 C)
        let r_true = 5.3;
        let tau_true = 425.0;
        let c_true = tau_true / r_true;
        let ta_new = 30.0;
        let mut t: f64 = ta_new + 3.0;
        let mut last = invalid(0, 0.0);
        // Only 4 minutes (240s -> ~23 steps), far below cold-start 60-step barrier
        for sec in 0..240u64 {
            let p = if sec < 120 { 1.4 } else { 2.8 };
            t += (p - (t - ta_new) / r_true) / c_true;
            let meas = (t * 10.0).round() / 10.0;
            last = est.push_sample(1_000 + sec * 1_000, meas, p, 38.0);
        }
        assert!(
            last.valid && last.confidence >= 45,
            "seeded prior must unlock closed-loop within 4 min (valid={} conf={} steps={})",
            last.valid,
            last.confidence,
            last.steps
        );
        assert!(
            (last.r_theta_c_per_w - r_true).abs() < 1.2,
            "R_theta drifted too far from prior: {}",
            last.r_theta_c_per_w
        );
        assert!(
            (last.ambient_c - ta_new).abs() < 2.2,
            "extrinsic ambient failed to lock on new room temp (got {}, expected ~{})",
            last.ambient_c,
            ta_new
        );
    }

    #[test]
    fn screen_off_nap_preserves_validated_chassis_twin_across_gap() {
        let mut est = new_thermal_model_estimator();
        let mut rng = Lcg(42);
        let r_true = 5.4;
        let tau_true = 420.0;
        let c_true = tau_true / r_true;
        let ta = 27.0;
        let mut t = ta + 3.0;
        let mut p = 1.8;
        let mut ts = 1_000u64;
        let mut before = invalid(0, 0.0);
        for sec in 0..3600u64 {
            if sec % 40 == 0 {
                p = 0.7 + rng.next() * 4.5;
            }
            t += (p - (t - ta) / r_true) / c_true;
            before = est.push_sample(ts, (t * 10.0).round() / 10.0, p, 38.0);
            ts += 1_000;
        }
        assert!(before.valid && before.confidence >= 60);

        // Simulate a 15-minute ScreenOff nap (> MAX_GAP_MS = 120s)
        ts += 900_000;
        t = ta + 2.0;
        let mut after = invalid(0, 0.0);
        for sec in 0..260u64 {
            p = if sec < 130 { 1.5 } else { 2.6 };
            t += (p - (t - ta) / r_true) / c_true;
            after = est.push_sample(ts, (t * 10.0).round() / 10.0, p, 38.0);
            ts += 1_000;
        }
        assert!(
            after.valid && after.confidence >= 45,
            "ScreenOff nap must preserve intrinsic twin without 10-min amnesia (valid={} conf={})",
            after.valid,
            after.confidence
        );
    }

    #[test]
    fn seeded_prior_survives_coarse_1c_unexcited_browsing_in_new_room() {
        let mut est = new_thermal_model_estimator();
        let r_true = 5.3;
        let tau_true = 425.0;
        let c_true = tau_true / r_true;
        assert!(est.seed_prior(r_true, tau_true, 80));

        // Wake up on a coarse 1 C integer battery sensor (like PARROTPRO) in a +5 C warmer room (31 C)
        // doing steady low-excitation browsing (std_p < 0.08 W) where cold-start would fail or drift.
        let ta_new = 31.0;
        let mut t: f64 = 36.2;
        let mut last = invalid(0, 0.0);
        for sec in 0..300u64 {
            let p = 1.35 + ((sec % 30) as f64 / 30.0) * 0.12;
            t += (p - (t - ta_new) / r_true) / c_true;
            let meas_1c = t.round();
            last = est.push_sample(1_000 + sec * 1_000, meas_1c, p, 38.0);
        }
        assert!(
            last.valid && last.confidence >= 45,
            "tightened prior must stay valid on 1C coarse sensor (valid={} conf={} steps={})",
            last.valid,
            last.confidence,
            last.steps
        );
        assert!(
            (last.r_theta_c_per_w - r_true).abs() < 0.85,
            "tightened Bayesian prior must not corrupt R_theta on 1C sensor (got {}, true {})",
            last.r_theta_c_per_w,
            r_true
        );
        assert!(
            (last.tau_s - tau_true).abs() < 85.0,
            "tightened Bayesian prior must not corrupt tau on 1C sensor (got {}, true {})",
            last.tau_s,
            tau_true
        );
        assert!(
            (last.ambient_c - ta_new).abs() < 2.5,
            "extrinsic T_amb must absorb new room temp (got {}, expected ~{})",
            last.ambient_c,
            ta_new
        );
    }
}
