//! Image decoding, resizing, cropping, filters and transformations, with hard limits against decompression bombs.

use crate::compute::{luma, luma_histogram, par_pixels};
use crate::control::{CancelToken, Progress, ProgressListener};
use crate::error::{EngineError, EngineResult};
use crate::storage::AtomicFile;
use crate::Engine;
use image::codecs::jpeg::JpegEncoder;
use image::codecs::png::PngEncoder;
use image::codecs::webp::WebPEncoder;
use image::imageops::{self, FilterType};
use image::{DynamicImage, ImageDecoder, ImageEncoder, ImageReader, Limits, RgbaImage};
use std::fs::File;
use std::io::{BufReader, Write};
use std::path::Path;
use std::sync::Arc;

#[derive(uniffi::Enum, Debug, Clone, Copy, PartialEq)]
pub enum ImageOutputFormat {
    Jpeg,
    Png,
    /// Lossless WebP.
    Webp,
}

#[derive(uniffi::Enum, Debug, Clone, Copy)]
pub enum ResizeFilter {
    Nearest,
    Bilinear,
    CatmullRom,
    Lanczos3,
}

impl From<ResizeFilter> for FilterType {
    fn from(f: ResizeFilter) -> Self {
        match f {
            ResizeFilter::Nearest => FilterType::Nearest,
            ResizeFilter::Bilinear => FilterType::Triangle,
            ResizeFilter::CatmullRom => FilterType::CatmullRom,
            ResizeFilter::Lanczos3 => FilterType::Lanczos3,
        }
    }
}

#[derive(uniffi::Enum, Debug, Clone)]
pub enum ImageOp {
    /// Shrinks to fit inside the box, keeping the aspect ratio. Never enlarges.
    FitWithin {
        max_width: u32,
        max_height: u32,
    },
    Resize {
        width: u32,
        height: u32,
        filter: ResizeFilter,
    },
    Crop {
        x: u32,
        y: u32,
        width: u32,
        height: u32,
    },
    /// Clockwise quarter turns (1 = 90 degrees).
    Rotate {
        quarter_turns: u8,
    },
    FlipHorizontal,
    FlipVertical,
    Grayscale,
    /// -255..255 added to every colour channel.
    Brightness {
        delta: i32,
    },
    /// 1.0 keeps the image unchanged.
    Contrast {
        factor: f32,
    },
    Blur {
        sigma: f32,
    },
    Sharpen {
        sigma: f32,
        threshold: i32,
    },
    Invert,
}

#[derive(uniffi::Record, Debug, Clone)]
pub struct ImageRequest {
    pub input_path: String,
    pub output_path: String,
    pub ops: Vec<ImageOp>,
    pub format: ImageOutputFormat,
    /// JPEG quality 1..100 (ignored for PNG and WebP).
    pub quality: u8,
}

#[derive(uniffi::Record, Debug, Clone)]
pub struct ImageInfo {
    pub width: u32,
    pub height: u32,
    pub format: String,
    pub file_size: u64,
}

#[derive(uniffi::Record, Debug, Clone)]
pub struct ImageOutput {
    pub width: u32,
    pub height: u32,
    pub bytes_written: u64,
}

fn open_reader(path: &str) -> EngineResult<ImageReader<BufReader<File>>> {
    let reader = ImageReader::new(BufReader::new(File::open(path)?)).with_guessed_format()?;
    if reader.format().is_none() {
        return Err(EngineError::unsupported("not a supported image (JPEG, PNG, WebP, GIF or BMP)"));
    }
    Ok(reader)
}

fn check_dimensions(w: u32, h: u32, max_pixels: u64) -> EngineResult<()> {
    if w == 0 || h == 0 {
        return Err(EngineError::corrupted("image has no pixels"));
    }
    let pixels = w as u64 * h as u64;
    if pixels > max_pixels {
        return Err(EngineError::limit(format!("image is {w}x{h}, more than {max_pixels} pixels")));
    }
    Ok(())
}

/// Decodes an image with a pixel and allocation budget, applying the camera (EXIF) orientation.
pub fn decode_oriented(path: &str, max_pixels: u64, max_bytes: u64) -> EngineResult<DynamicImage> {
    let size = std::fs::metadata(path)?.len();
    if size > max_bytes {
        return Err(EngineError::limit("image file is too large"));
    }
    let mut reader = open_reader(path)?;
    let mut limits = Limits::default();
    // Worst case is 16-bit RGBA (8 bytes per pixel) plus decoder scratch space.
    limits.max_alloc = Some(max_pixels.saturating_mul(10).min(1 << 31));
    reader.limits(limits);
    let mut decoder = reader.into_decoder()?;
    let (w, h) = decoder.dimensions();
    check_dimensions(w, h, max_pixels)?;
    let orientation = decoder.orientation().unwrap_or(image::metadata::Orientation::NoTransforms);
    let mut img = DynamicImage::from_decoder(decoder)?;
    img.apply_orientation(orientation);
    Ok(img)
}

fn fit_dimensions(w: u32, h: u32, mw: u32, mh: u32) -> (u32, u32) {
    if w <= mw && h <= mh {
        return (w, h);
    }
    let scale = (mw as f64 / w as f64).min(mh as f64 / h as f64);
    (
        ((w as f64 * scale).round() as u32).max(1),
        ((h as f64 * scale).round() as u32).max(1),
    )
}

pub fn apply_op(img: DynamicImage, op: &ImageOp, max_pixels: u64) -> EngineResult<DynamicImage> {
    let (w, h) = (img.width(), img.height());
    Ok(match op {
        ImageOp::FitWithin { max_width, max_height } => {
            if *max_width == 0 || *max_height == 0 {
                return Err(EngineError::invalid("fit box must be larger than zero"));
            }
            let (nw, nh) = fit_dimensions(w, h, *max_width, *max_height);
            if (nw, nh) == (w, h) {
                img
            } else {
                img.resize_exact(nw, nh, FilterType::Triangle)
            }
        }
        ImageOp::Resize { width, height, filter } => {
            check_dimensions(*width, *height, max_pixels).map_err(|e| match e {
                EngineError::Corrupted { .. } => EngineError::invalid("resize target must be larger than zero"),
                other => other,
            })?;
            img.resize_exact(*width, *height, (*filter).into())
        }
        ImageOp::Crop { x, y, width, height } => {
            let fits = *width > 0
                && *height > 0
                && x.checked_add(*width).is_some_and(|r| r <= w)
                && y.checked_add(*height).is_some_and(|b| b <= h);
            if !fits {
                return Err(EngineError::invalid(format!("crop rectangle is outside the {w}x{h} image")));
            }
            img.crop_imm(*x, *y, *width, *height)
        }
        ImageOp::Rotate { quarter_turns } => match quarter_turns % 4 {
            1 => img.rotate90(),
            2 => img.rotate180(),
            3 => img.rotate270(),
            _ => img,
        },
        ImageOp::FlipHorizontal => img.fliph(),
        ImageOp::FlipVertical => img.flipv(),
        ImageOp::Grayscale => map_pixels(img, |p| {
            let l = luma(p[0], p[1], p[2]);
            p[0] = l;
            p[1] = l;
            p[2] = l;
        }),
        ImageOp::Brightness { delta } => {
            let d = (*delta).clamp(-255, 255);
            map_pixels(img, move |p| {
                p[..3].iter_mut().for_each(|c| *c = (*c as i32 + d).clamp(0, 255) as u8)
            })
        }
        ImageOp::Contrast { factor } => {
            if !factor.is_finite() || *factor < 0.0 {
                return Err(EngineError::invalid("contrast factor must be a positive number"));
            }
            let mut lut = [0u8; 256];
            for (i, v) in lut.iter_mut().enumerate() {
                *v = ((i as f32 - 128.0) * factor + 128.0).round().clamp(0.0, 255.0) as u8;
            }
            map_pixels(img, move |p| p[..3].iter_mut().for_each(|c| *c = lut[*c as usize]))
        }
        ImageOp::Invert => map_pixels(img, |p| p[..3].iter_mut().for_each(|c| *c = 255 - *c)),
        ImageOp::Blur { sigma } => {
            check_sigma(*sigma)?;
            DynamicImage::ImageRgba8(imageops::blur(&img.into_rgba8(), *sigma))
        }
        ImageOp::Sharpen { sigma, threshold } => {
            check_sigma(*sigma)?;
            DynamicImage::ImageRgba8(imageops::unsharpen(&img.into_rgba8(), *sigma, (*threshold).clamp(0, 255)))
        }
    })
}

fn check_sigma(s: f32) -> EngineResult<()> {
    if s.is_finite() && s > 0.0 && s <= 50.0 {
        Ok(())
    } else {
        Err(EngineError::invalid("sigma must be between 0 and 50"))
    }
}

fn map_pixels<F: Fn(&mut [u8]) + Send + Sync>(img: DynamicImage, f: F) -> DynamicImage {
    let mut rgba: RgbaImage = img.into_rgba8();
    par_pixels(&mut rgba, f);
    DynamicImage::ImageRgba8(rgba)
}

/// JPEG has no transparency: transparent areas are composed onto white instead of turning black.
fn flatten_on_white(img: &DynamicImage) -> image::RgbImage {
    if !img.color().has_alpha() {
        return img.to_rgb8();
    }
    let rgba = img.to_rgba8();
    image::RgbImage::from_fn(rgba.width(), rgba.height(), |x, y| {
        let p = rgba.get_pixel(x, y);
        let a = p[3] as u32;
        let mix = |c: u8| ((c as u32 * a + 255 * (255 - a)) / 255) as u8;
        image::Rgb([mix(p[0]), mix(p[1]), mix(p[2])])
    })
}

pub fn encode<W: Write>(img: &DynamicImage, format: ImageOutputFormat, quality: u8, w: W) -> EngineResult<()> {
    match format {
        ImageOutputFormat::Jpeg => {
            let rgb = flatten_on_white(img);
            JpegEncoder::new_with_quality(w, quality.clamp(1, 100)).write_image(
                &rgb,
                rgb.width(),
                rgb.height(),
                image::ExtendedColorType::Rgb8,
            )?;
        }
        ImageOutputFormat::Png => {
            let rgba = img.to_rgba8();
            PngEncoder::new(w).write_image(&rgba, rgba.width(), rgba.height(), image::ExtendedColorType::Rgba8)?;
        }
        ImageOutputFormat::Webp => {
            let rgba = img.to_rgba8();
            WebPEncoder::new_lossless(w).write_image(&rgba, rgba.width(), rgba.height(), image::ExtendedColorType::Rgba8)?;
        }
    }
    Ok(())
}

#[uniffi::export]
impl Engine {
    /// Reads only the header: cheap, and safe to call on untrusted files.
    pub fn image_info(&self, path: String) -> Result<ImageInfo, EngineError> {
        let file_size = std::fs::metadata(&path)?.len();
        let reader = open_reader(&path)?;
        let format = reader.format().map(|f| format!("{f:?}").to_lowercase()).unwrap_or_default();
        let mut decoder = reader.into_decoder()?;
        let (mut width, mut height) = decoder.dimensions();
        use image::metadata::Orientation as O;
        if matches!(
            decoder.orientation().unwrap_or(O::NoTransforms),
            O::Rotate90 | O::Rotate270 | O::Rotate90FlipH | O::Rotate270FlipH
        ) {
            std::mem::swap(&mut width, &mut height);
        }
        Ok(ImageInfo {
            width,
            height,
            format,
            file_size,
        })
    }

    /// Decodes, applies `ops` in order and writes the result. The output is replaced atomically.
    pub fn image_transform(
        &self,
        request: ImageRequest,
        cancel: Arc<CancelToken>,
        progress: Option<Arc<dyn ProgressListener>>,
    ) -> Result<ImageOutput, EngineError> {
        if request.ops.len() > 64 {
            return Err(EngineError::limit("too many image operations"));
        }
        let progress = Progress::new(progress, request.ops.len() as u64 + 2);
        cancel.check()?;
        let max_pixels = self.cfg.max_image_pixels;
        self.pool.install(|| {
            let mut img = decode_oriented(&request.input_path, max_pixels, self.cfg.max_input_bytes)?;
            progress.report(1);
            for (i, op) in request.ops.iter().enumerate() {
                cancel.check()?;
                img = apply_op(img, op, max_pixels)?;
                progress.report(i as u64 + 2);
            }
            cancel.check()?;
            let mut out = AtomicFile::create(Path::new(&request.output_path))?;
            {
                let mut w = out.writer();
                encode(&img, request.format, request.quality, &mut w)?;
                w.flush()?;
            }
            cancel.check()?;
            let bytes_written = out.commit()?;
            progress.report(request.ops.len() as u64 + 2);
            Ok(ImageOutput {
                width: img.width(),
                height: img.height(),
                bytes_written,
            })
        })
    }

    /// 256-bin brightness histogram (computed in parallel).
    pub fn image_histogram(&self, path: String) -> Result<Vec<u64>, EngineError> {
        self.pool.install(|| {
            let img = decode_oriented(&path, self.cfg.max_image_pixels, self.cfg.max_input_bytes)?.into_rgba8();
            Ok(luma_histogram(&img))
        })
    }
}
