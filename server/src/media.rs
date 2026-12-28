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
    Ok(Stored { sha256, width, height })
}
