//! Processing of raw video frames (YUV 4:2:0). Decoding and encoding use Android's hardware codecs on the
//! Kotlin side; the pixel work happens here.

use crate::error::{EngineError, EngineResult};
use crate::image_ops::{encode, ImageOutputFormat};
use crate::Engine;
use image::{imageops, DynamicImage, GrayImage, RgbImage};
use rayon::prelude::*;

const MAX_SIDE: u32 = 4096;

/// Planes exactly as Android's `Image` describes them (strides included), so no repacking is needed in Kotlin.
#[derive(uniffi::Record, Debug, Clone)]
pub struct YuvFrame {
    pub width: u32,
    pub height: u32,
    pub y: Vec<u8>,
    pub u: Vec<u8>,
    pub v: Vec<u8>,
    pub y_row_stride: u32,
    pub uv_row_stride: u32,
    pub uv_pixel_stride: u32,
}

#[derive(uniffi::Enum, Debug, Clone)]
pub enum FrameOp {
    /// Shrinks so the longer side is at most `max_side` (result dimensions are even).
    ScaleDown {
        max_side: u32,
    },
    Grayscale,
    Brightness {
        delta: i32,
    },
    Contrast {
        factor: f32,
    },
}

#[derive(uniffi::Record, Debug, Clone)]
pub struct FrameStats {
    /// 0..255
    pub mean_luma: f32,
    pub contrast: f32,
    /// Variance of the Laplacian: higher means sharper.
    pub sharpness: f32,
    pub is_black: bool,
}

/// Tightly packed I420.
struct Planes {
    w: u32,
    h: u32,
    y: GrayImage,
    u: GrayImage,
    v: GrayImage,
}

fn extract(src: &[u8], w: u32, h: u32, row: usize, step: usize, name: &str) -> EngineResult<GrayImage> {
    let (wu, hu) = (w as usize, h as usize);
    let need = row.checked_mul(hu - 1).and_then(|v| v.checked_add((wu - 1) * step + 1));
    if step == 0 || row < (wu - 1) * step + 1 || need.is_none_or(|n| src.len() < n) {
        return Err(EngineError::invalid(format!(
            "{name} plane is smaller than the frame size requires"
        )));
    }
    let mut out = Vec::with_capacity(wu * hu);
    for r in 0..hu {
        let line = &src[r * row..];
        if step == 1 {
            out.extend_from_slice(&line[..wu]);
        } else {
            out.extend((0..wu).map(|c| line[c * step]));
        }
    }
    GrayImage::from_raw(w, h, out).ok_or_else(|| EngineError::Internal {
        detail: "plane size".into(),
    })
}

fn planes(f: &YuvFrame) -> EngineResult<Planes> {
    let (w, h) = (f.width, f.height);
    if w < 2 || h < 2 || w > MAX_SIDE || h > MAX_SIDE {
        return Err(EngineError::invalid(format!("unsupported frame size {w}x{h}")));
    }
    let (cw, ch) = (w.div_ceil(2), h.div_ceil(2));
    Ok(Planes {
        w,
        h,
        y: extract(&f.y, w, h, f.y_row_stride as usize, 1, "Y")?,
        u: extract(&f.u, cw, ch, f.uv_row_stride as usize, f.uv_pixel_stride as usize, "U")?,
        v: extract(&f.v, cw, ch, f.uv_row_stride as usize, f.uv_pixel_stride as usize, "V")?,
    })
}

fn pack(p: Planes) -> YuvFrame {
    let cw = p.w.div_ceil(2);
    YuvFrame {
        width: p.w,
        height: p.h,
        y_row_stride: p.w,
        uv_row_stride: cw,
        uv_pixel_stride: 1,
        y: p.y.into_raw(),
        u: p.u.into_raw(),
        v: p.v.into_raw(),
    }
}

fn scaled_size(w: u32, h: u32, max_side: u32) -> (u32, u32) {
    let longer = w.max(h);
    if longer <= max_side {
        return (w, h);
    }
    let even = |v: u32| (((v as u64 * max_side as u64 / longer as u64) as u32) & !1).max(2);
    (even(w), even(h))
}

fn apply(mut p: Planes, op: &FrameOp) -> EngineResult<Planes> {
    match op {
        FrameOp::ScaleDown { max_side } => {
            if *max_side < 16 {
                return Err(EngineError::invalid("max_side must be at least 16"));
            }
            let (w, h) = scaled_size(p.w, p.h, *max_side);
            if (w, h) != (p.w, p.h) {
                let (cw, ch) = (w.div_ceil(2), h.div_ceil(2));
                p.y = imageops::resize(&p.y, w, h, imageops::FilterType::Triangle);
                p.u = imageops::resize(&p.u, cw, ch, imageops::FilterType::Triangle);
                p.v = imageops::resize(&p.v, cw, ch, imageops::FilterType::Triangle);
                p.w = w;
                p.h = h;
            }
        }
        FrameOp::Grayscale => {
            p.u.iter_mut().for_each(|c| *c = 128);
            p.v.iter_mut().for_each(|c| *c = 128);
        }
        FrameOp::Brightness { delta } => {
            let d = (*delta).clamp(-255, 255);
            p.y.par_iter_mut().for_each(|c| *c = (*c as i32 + d).clamp(0, 255) as u8);
        }
        FrameOp::Contrast { factor } => {
            if !factor.is_finite() || *factor < 0.0 {
                return Err(EngineError::invalid("contrast factor must be a positive number"));
            }
            let f = *factor;
            p.y.par_iter_mut()
                .for_each(|c| *c = ((*c as f32 - 128.0) * f + 128.0).clamp(0.0, 255.0) as u8);
        }
    }
    Ok(p)
}

/// BT.601 limited range, which is what phone video decoders produce.
fn to_rgb(p: &Planes) -> RgbImage {
    let (w, h) = (p.w as usize, p.h as usize);
    let cw = w.div_ceil(2);
    let (y, u, v) = (p.y.as_raw(), p.u.as_raw(), p.v.as_raw());
    let mut rgb = vec![0u8; w * h * 3];
    rgb.par_chunks_mut(w * 3).enumerate().for_each(|(row, line)| {
        for col in 0..w {
            let c = (y[row * w + col] as i32 - 16).max(0) * 298;
            let d = u[(row / 2) * cw + col / 2] as i32 - 128;
            let e = v[(row / 2) * cw + col / 2] as i32 - 128;
            let clamp = |x: i32| ((x + 128) >> 8).clamp(0, 255) as u8;
            line[col * 3] = clamp(c + 409 * e);
            line[col * 3 + 1] = clamp(c - 100 * d - 208 * e);
            line[col * 3 + 2] = clamp(c + 516 * d);
        }
    });
    RgbImage::from_raw(p.w, p.h, rgb).unwrap_or_else(|| RgbImage::new(p.w, p.h))
}

#[uniffi::export]
impl Engine {
    /// Applies the operations and returns a tightly packed I420 frame.
    pub fn video_process_frame(&self, frame: YuvFrame, ops: Vec<FrameOp>) -> Result<YuvFrame, EngineError> {
        if ops.len() > 16 {
            return Err(EngineError::limit("too many frame operations"));
        }
        self.pool.install(|| {
            let mut p = planes(&frame)?;
            for op in &ops {
                p = apply(p, op)?;
            }
            Ok(pack(p))
        })
    }

    /// Brightness, contrast and sharpness of a frame (used to pick a good thumbnail).
    pub fn video_analyze_frame(&self, frame: YuvFrame) -> Result<FrameStats, EngineError> {
        let p = planes(&frame)?;
        let data = p.y.as_raw();
        let n = data.len() as f64;
        let mean = data.iter().map(|v| *v as u64).sum::<u64>() as f64 / n;
        let var = data.iter().map(|v| (*v as f64 - mean).powi(2)).sum::<f64>() / n;
        let (w, h) = (p.w as usize, p.h as usize);
        let (mut sum, mut sq, mut count) = (0f64, 0f64, 0u64);
        for y in (1..h.saturating_sub(1)).step_by(2) {
            for x in (1..w.saturating_sub(1)).step_by(2) {
                let i = y * w + x;
                let l = data[i - 1] as i32 + data[i + 1] as i32 + data[i - w] as i32 + data[i + w] as i32 - 4 * data[i] as i32;
                sum += l as f64;
                sq += (l * l) as f64;
                count += 1;
            }
        }
        let sharp = if count == 0 {
            0.0
        } else {
            sq / count as f64 - (sum / count as f64).powi(2)
        };
        Ok(FrameStats {
            mean_luma: mean as f32,
            contrast: var.sqrt() as f32,
            sharpness: sharp as f32,
            is_black: mean < 24.0 && var.sqrt() < 12.0,
        })
    }

    /// How different two frames are, 0 (identical) to 1. Useful for scene changes.
    pub fn video_frame_difference(&self, a: YuvFrame, b: YuvFrame) -> Result<f32, EngineError> {
        let (pa, pb) = (planes(&a)?, planes(&b)?);
        if (pa.w, pa.h) != (pb.w, pb.h) {
            return Err(EngineError::invalid("frames have different sizes"));
        }
        let total: u64 = pa.y.as_raw().iter().zip(pb.y.as_raw()).map(|(x, y)| x.abs_diff(*y) as u64).sum();
        Ok((total as f64 / pa.y.as_raw().len() as f64 / 255.0) as f32)
    }

    /// A JPEG picture of a frame, turned upright (`quarter_turns` clockwise) and limited to `max_side` pixels.
    pub fn video_frame_to_jpeg(&self, frame: YuvFrame, quarter_turns: u8, max_side: u32, quality: u8) -> Result<Vec<u8>, EngineError> {
        if max_side < 16 {
            return Err(EngineError::invalid("max_side must be at least 16"));
        }
        self.pool.install(|| {
            let p = apply(planes(&frame)?, &FrameOp::ScaleDown { max_side })?;
            let mut img = DynamicImage::ImageRgb8(to_rgb(&p));
            img = match quarter_turns % 4 {
                1 => img.rotate90(),
                2 => img.rotate180(),
                3 => img.rotate270(),
                _ => img,
            };
            let mut out = Vec::new();
            encode(&img, ImageOutputFormat::Jpeg, quality, &mut out)?;
            Ok(out)
        })
    }
}
