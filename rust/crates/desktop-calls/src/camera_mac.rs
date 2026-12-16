//! The camera on macOS: AVFoundation through `camera_mac.m` (nokhwa's AVFoundation backend
//! mislabels frames), its NV12 frames turned into I420 for the same sinks as on Windows and Linux.

use std::{
    ffi::{CStr, c_char, c_int, c_void},
    sync::{Mutex, PoisonError},
    time::{Duration, Instant},
};

use livekit::webrtc::{native::yuv_helper, prelude::I420Buffer};

use super::{HEIGHT, WIDTH};

#[repr(C)]
struct RawCamera {
    _private: [u8; 0],
}

type OnFrame = extern "C" fn(
    user: *mut c_void,
    y: *const u8,
    stride_y: c_int,
    uv: *const u8,
    stride_uv: c_int,
    width: c_int,
    height: c_int,
);

unsafe extern "C" {
    fn est_camera_count() -> c_int;
    fn est_camera_open(
        index: c_int,
        width: c_int,
        height: c_int,
        on_frame: OnFrame,
        user: *mut c_void,
        error: *mut c_char,
        error_len: usize,
    ) -> *mut RawCamera;
    fn est_camera_close(camera: *mut RawCamera);
}

/// Where the frames go: the sink, and when the camera started.
struct Feed {
    sink: Box<dyn FnMut(I420Buffer, Duration) + Send>,
    started: Instant,
}

/// The camera, capturing until dropped.
pub struct CameraCapture {
    raw: *mut RawCamera,
    feed: *mut Mutex<Feed>,
}

// The camera is only closed (once, on drop); the feed is behind a mutex.
unsafe impl Send for CameraCapture {}
unsafe impl Sync for CameraCapture {}

impl CameraCapture {
    /// How many cameras there are.
    pub fn count() -> usize {
        // SAFETY: no arguments.
        usize::try_from(unsafe { est_camera_count() }).unwrap_or(0)
    }

    /// Opens the first camera (see [`Self::start_at`]).
    pub fn start(sink: impl FnMut(I420Buffer, Duration) + Send + 'static) -> Result<Self, String> {
        Self::start_at(0, sink)
    }

    /// Opens camera `index` (of [`Self::count`]), asking macOS for permission the first time;
    /// `sink` gets each picture as I420, with when it was taken (since the camera started), on
    /// the capture's queue.
    pub fn start_at(
        index: usize,
        sink: impl FnMut(I420Buffer, Duration) + Send + 'static,
    ) -> Result<Self, String> {
        let feed = Box::into_raw(Box::new(Mutex::new(Feed {
            sink: Box::new(sink),
            started: Instant::now(),
        })));
        let mut error = [0 as c_char; 256];
        // SAFETY: `feed` stays alive until the camera is closed (drop, or below on failure);
        // `error` has room for `error.len()` bytes and comes back NUL-terminated.
        let raw = unsafe {
            est_camera_open(
                c_int::try_from(index).unwrap_or(c_int::MAX),
                WIDTH as c_int,
                HEIGHT as c_int,
                take_frame,
                feed.cast(),
                error.as_mut_ptr(),
                error.len(),
            )
        };
        if raw.is_null() {
            // SAFETY: made above and not handed on (the camera didn't open).
            drop(unsafe { Box::from_raw(feed) });
            // SAFETY: NUL-terminated (zeroed, or written by strlcpy).
            let reason = unsafe { CStr::from_ptr(error.as_ptr()) }.to_string_lossy().into_owned();
            return Err(if reason.is_empty() {
                "the camera can't start".to_owned()
            } else {
                reason
            });
        }
        Ok(Self { raw, feed })
    }
}

impl Drop for CameraCapture {
    fn drop(&mut self) {
        // SAFETY: opened by est_camera_open, closed once; no frame comes after it returns, so the
        // feed can go.
        unsafe {
            est_camera_close(self.raw);
            drop(Box::from_raw(self.feed));
        }
    }
}

/// One NV12 frame from the camera, into the sink as I420.
extern "C" fn take_frame(
    user: *mut c_void,
    y: *const u8,
    stride_y: c_int,
    uv: *const u8,
    stride_uv: c_int,
    width: c_int,
    height: c_int,
) {
    if width < 2 || height < 2 || y.is_null() || uv.is_null() || stride_y < width || stride_uv < width
    {
        return;
    }
    // I420 wants even sizes: an odd last row or column is left out.
    let (w, h) = ((width as u32) & !1, (height as u32) & !1);
    let rows = height as usize;
    // SAFETY: the luma plane has `height` rows of `stride_y` bytes, the chroma plane half as
    // many rows (rounded up) of `stride_uv`; both stay locked for this call.
    let (src_y, src_uv) = unsafe {
        (
            std::slice::from_raw_parts(y, stride_y as usize * rows),
            std::slice::from_raw_parts(uv, stride_uv as usize * rows.div_ceil(2)),
        )
    };
    let mut i420 = I420Buffer::new(w, h);
    let (sy, su, sv) = i420.strides();
    let (dy, du, dv) = i420.data_mut();
    yuv_helper::nv12_to_i420(
        src_y,
        stride_y as u32,
        src_uv,
        stride_uv as u32,
        dy,
        sy,
        du,
        su,
        dv,
        sv,
        w as i32,
        h as i32,
    );
    // SAFETY: `user` is the feed handed to est_camera_open, alive until the camera closes.
    let feed = unsafe { &*user.cast::<Mutex<Feed>>() };
    let mut feed = feed.lock().unwrap_or_else(PoisonError::into_inner);
    let at = feed.started.elapsed();
    (feed.sink)(i420, at);
}

#[cfg(test)]
mod tests {
    use super::*;

    /// The camera list comes back (AVFoundation links and runs; asking for none needs no
    /// permission). Opening one would ask macOS for permission, which a test can't answer.
    #[test]
    fn lists_cameras() {
        let count = CameraCapture::count();
        assert!(count < 64, "a sane number of cameras: {count}");
    }
}
