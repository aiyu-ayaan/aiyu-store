//! Icons and screenshots: checked, scaled down and stored as WebP under the hash of their content.

use anyhow::Context;
use image::{ImageReader, Limits, imageops::FilterType};
use libwebp_sys as webp;
use sha2::{Digest, Sha256};
use std::{io::Cursor, path::Path};

const ICON: u32 = 512;
const SCREENSHOT: u32 = 1600;
const MAX_SIDE: u32 = 8000;

pub struct Stored {
    pub sha256: String,
    pub width: u32,
    pub height: u32,
    /// The strongest colour of an icon, as `#rrggbb`. None for a grey one and for screenshots.
    pub color: Option<String>,
}

fn encode(rgba: &[u8], width: u32, height: u32) -> anyhow::Result<Vec<u8>> {
    let mut out = std::ptr::null_mut();
    // SAFETY: `rgba` holds width * height * 4 bytes, and libwebp owns `out` until WebPFree.
    unsafe {
        let size = webp::WebPEncodeRGBA(rgba.as_ptr(), width as i32, height as i32, width as i32 * 4, 86.0, &mut out);
        anyhow::ensure!(size > 0 && !out.is_null(), "WebP encoding failed");
        let bytes = std::slice::from_raw_parts(out, size).to_vec();
        webp::WebPFree(out.cast());
        Ok(bytes)
    }
}

/// Groups the pixels by hue and takes the group with the most colour in it. Large pale areas lose against a small
/// strong one, so a white icon with an orange dot is orange.
fn strongest_color(rgba: &image::RgbaImage) -> Option<String> {
    let mut hues = [[0f64; 4]; 24];
    for p in rgba.pixels().step_by(7).filter(|p| p[3] > 127) {
        let [r, g, b] = [p[0], p[1], p[2]].map(f64::from);
        let (max, min) = (r.max(g).max(b), r.min(g).min(b));
        let chroma = max - min;
        if chroma < 24.0 {
            continue;
        }
        let hue = if max == r { ((g - b) / chroma).rem_euclid(6.0) } else if max == g { (b - r) / chroma + 2.0 } else { (r - g) / chroma + 4.0 };
        let slot = &mut hues[(hue * 4.0) as usize % 24];
        for (sum, value) in slot.iter_mut().zip([chroma, r * chroma, g * chroma, b * chroma]) {
            *sum += value;
        }
    }
    let [weight, r, g, b] = hues.into_iter().max_by(|a, b| a[0].total_cmp(&b[0]))?;
    (weight > 0.0).then(|| format!("#{:02x}{:02x}{:02x}", (r / weight) as u8, (g / weight) as u8, (b / weight) as u8))
}

/// Slow: call it on a blocking thread. The error is meant for the person who publishes.
pub fn store(folder: &Path, data: &[u8], icon: bool) -> anyhow::Result<Stored> {
    let mut reader = ImageReader::new(Cursor::new(data)).with_guessed_format()?;
    let mut limits = Limits::default();
    limits.max_image_width = Some(MAX_SIDE);
    limits.max_image_height = Some(MAX_SIDE);
    reader.limits(limits);
    let mut picture = reader.decode().context("not a readable PNG, JPEG or WebP image")?;
    anyhow::ensure!(!icon || picture.width() == picture.height(), "the icon must be square");
    let side = if icon { ICON } else { SCREENSHOT };
    if picture.width().max(picture.height()) > side {
        picture = picture.resize(side, side, FilterType::Lanczos3);
    }
    let rgba = picture.to_rgba8();
    let (width, height) = rgba.dimensions();
    let bytes = encode(&rgba, width, height)?;
    let sha256 = hex::encode(Sha256::digest(&bytes));
    let target = folder.join(format!("{sha256}.webp"));
    if !target.exists() {
        // Written beside and renamed, so a crash leaves no half image under a final name.
        let part = folder.join(format!("{sha256}.part"));
        std::fs::write(&part, &bytes)?;
        std::fs::rename(&part, &target)?;
    }
    Ok(Stored { sha256, width, height, color: if icon { strongest_color(&rgba) } else { None } })
}

#[cfg(test)]
mod tests {
    use super::*;
    use image::{Rgba, RgbaImage};

    #[test]
    fn a_small_strong_colour_wins_over_grey() {
        let icon = RgbaImage::from_fn(64, 64, |x, y| if x < 16 && y < 16 { Rgba([230, 90, 10, 255]) } else { Rgba([250, 250, 248, 255]) });
        assert_eq!(strongest_color(&icon).as_deref(), Some("#e65a0a"));
        assert_eq!(strongest_color(&RgbaImage::from_pixel(8, 8, Rgba([20, 20, 22, 255]))), None);
        assert_eq!(strongest_color(&RgbaImage::from_pixel(8, 8, Rgba([255, 0, 0, 0]))), None);
    }
}
