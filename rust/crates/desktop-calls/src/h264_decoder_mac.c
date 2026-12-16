/* H.264 decoding for desktop WhatsApp video calls on macOS, with the system's VideoToolbox: the
 * FFmpeg in LiveKit's macOS WebRTC is built without its H.264 decoder (the build keeps FFmpeg's
 * default "Chromium" branding). The same functions as h264_decoder.c: Annex-B access units in,
 * I420 pictures out through a callback. See h264.rs. */

#include <stdint.h>
#include <stdlib.h>
#include <string.h>

#include <CoreFoundation/CoreFoundation.h>
#include <CoreMedia/CoreMedia.h>
#include <CoreVideo/CoreVideo.h>
#include <VideoToolbox/VideoToolbox.h>

typedef void (*EstPicture)(void *user, const uint8_t *y, int stride_y, const uint8_t *u,
                           int stride_u, const uint8_t *v, int stride_v, int width, int height);

typedef struct EstH264Decoder {
  /* The parameter sets the session was made for. */
  uint8_t sps[512];
  size_t sps_len;
  uint8_t pps[512];
  size_t pps_len;
  CMVideoFormatDescriptionRef format;
  VTDecompressionSessionRef session;
  /* The access unit's other NAL units, each after its 4-byte length (as VideoToolbox wants). */
  uint8_t *sample;
  size_t sample_capacity;
  /* NV12's interleaved colour split into U and V planes. */
  uint8_t *chroma;
  size_t chroma_capacity;
  /* Set for the length of one est_h264_decode. */
  EstPicture on_picture;
  void *user;
  int pictures;
} EstH264Decoder;

static int grow(uint8_t **buffer, size_t *capacity, size_t need) {
  if (*capacity >= need) return 0;
  uint8_t *grown = realloc(*buffer, need);
  if (grown == NULL) return -1;
  *buffer = grown;
  *capacity = need;
  return 0;
}

/* Called by VideoToolbox with each decoded picture (during VTDecompressionSessionDecodeFrame). */
static void on_decoded(void *ref, void *frame_ref, OSStatus status, VTDecodeInfoFlags flags,
                       CVImageBufferRef image, CMTime pts, CMTime duration) {
  (void)frame_ref;
  (void)flags;
  (void)pts;
  (void)duration;
  EstH264Decoder *d = ref;
  if (status != noErr || image == NULL || d->on_picture == NULL) return;
  if (CVPixelBufferGetPlaneCount(image) != 2) return;
  if (CVPixelBufferLockBaseAddress(image, kCVPixelBufferLock_ReadOnly) != kCVReturnSuccess) return;
  int width = (int)CVPixelBufferGetWidth(image);
  int height = (int)CVPixelBufferGetHeight(image);
  int cw = (width + 1) / 2, ch = (height + 1) / 2;
  const uint8_t *y = CVPixelBufferGetBaseAddressOfPlane(image, 0);
  const uint8_t *uv = CVPixelBufferGetBaseAddressOfPlane(image, 1);
  size_t stride_y = CVPixelBufferGetBytesPerRowOfPlane(image, 0);
  size_t stride_uv = CVPixelBufferGetBytesPerRowOfPlane(image, 1);
  if (y != NULL && uv != NULL && width > 0 && height > 0 &&
      grow(&d->chroma, &d->chroma_capacity, (size_t)cw * ch * 2) == 0) {
    uint8_t *u = d->chroma, *v = d->chroma + (size_t)cw * ch;
    for (int row = 0; row < ch; row++) {
      const uint8_t *src = uv + (size_t)row * stride_uv;
      for (int x = 0; x < cw; x++) {
        u[(size_t)row * cw + x] = src[2 * x];
        v[(size_t)row * cw + x] = src[2 * x + 1];
      }
    }
    d->on_picture(d->user, y, (int)stride_y, u, cw, v, cw, width, height);
    d->pictures++;
  }
  CVPixelBufferUnlockBaseAddress(image, kCVPixelBufferLock_ReadOnly);
}

static void end_session(EstH264Decoder *d) {
  if (d->session != NULL) {
    VTDecompressionSessionWaitForAsynchronousFrames(d->session);
    VTDecompressionSessionInvalidate(d->session);
    CFRelease(d->session);
    d->session = NULL;
  }
  if (d->format != NULL) {
    CFRelease(d->format);
    d->format = NULL;
  }
}

/* A session for the current SPS and PPS, giving NV12 pictures. */
static int start_session(EstH264Decoder *d) {
  end_session(d);
  const uint8_t *sets[2] = {d->sps, d->pps};
  size_t sizes[2] = {d->sps_len, d->pps_len};
  if (CMVideoFormatDescriptionCreateFromH264ParameterSets(kCFAllocatorDefault, 2, sets, sizes, 4,
                                                          &d->format) != noErr) {
    d->format = NULL;
    return -1;
  }
  int32_t pixels = kCVPixelFormatType_420YpCbCr8BiPlanarVideoRange;
  CFNumberRef number = CFNumberCreate(kCFAllocatorDefault, kCFNumberSInt32Type, &pixels);
  const void *keys[] = {kCVPixelBufferPixelFormatTypeKey};
  const void *values[] = {number};
  CFDictionaryRef attributes =
      CFDictionaryCreate(kCFAllocatorDefault, keys, values, 1, &kCFTypeDictionaryKeyCallBacks,
                         &kCFTypeDictionaryValueCallBacks);
  CFRelease(number);
  VTDecompressionOutputCallbackRecord callback = {on_decoded, d};
  OSStatus made = VTDecompressionSessionCreate(kCFAllocatorDefault, d->format, NULL, attributes,
                                               &callback, &d->session);
  CFRelease(attributes);
  if (made != noErr) {
    d->session = NULL;
    end_session(d);
    return -1;
  }
  return 0;
}

void est_h264_decoder_free(EstH264Decoder *d) {
  if (d == NULL) return;
  end_session(d);
  free(d->sample);
  free(d->chroma);
  free(d);
}

EstH264Decoder *est_h264_decoder_new(void) { return calloc(1, sizeof(EstH264Decoder)); }

/* The next NAL unit in data[*at..len) (after its start code): its start and length, or 0. */
static size_t next_nal(const uint8_t *data, size_t len, size_t *at, const uint8_t **nal) {
  size_t i = *at;
  while (i + 3 <= len && !(data[i] == 0 && data[i + 1] == 0 && data[i + 2] == 1)) i++;
  if (i + 3 > len) return 0;
  size_t start = i + 3, end = start;
  while (end + 3 <= len && !(data[end] == 0 && data[end + 1] == 0 &&
                             (data[end + 2] == 1 || (data[end + 2] == 0 && end + 3 < len &&
                                                     data[end + 3] == 1)))) {
    end++;
  }
  if (end + 3 > len) end = len;
  *at = end;
  *nal = data + start;
  return end - start;
}

/* Decodes one access unit: the number of pictures handed to `on_picture`, or a negative error. */
int est_h264_decode(EstH264Decoder *d, const uint8_t *data, size_t len, EstPicture on_picture,
                    void *user) {
  const uint8_t *sps = NULL, *pps = NULL, *nal = NULL;
  size_t sps_len = 0, pps_len = 0, at = 0, size, sample_len = 0;
  int slices = 0;
  while ((size = next_nal(data, len, &at, &nal)) > 0) {
    switch (nal[0] & 0x1f) {
      case 7: /* SPS */
        sps = nal;
        sps_len = size;
        break;
      case 8: /* PPS */
        pps = nal;
        pps_len = size;
        break;
      case 9: /* access unit delimiter */
        break;
      default:
        if (grow(&d->sample, &d->sample_capacity, sample_len + 4 + size) != 0) return -1;
        d->sample[sample_len] = (uint8_t)(size >> 24);
        d->sample[sample_len + 1] = (uint8_t)(size >> 16);
        d->sample[sample_len + 2] = (uint8_t)(size >> 8);
        d->sample[sample_len + 3] = (uint8_t)size;
        memcpy(d->sample + sample_len + 4, nal, size);
        sample_len += 4 + size;
        int type = nal[0] & 0x1f;
        if (type == 1 || type == 5) slices++;
        break;
    }
  }
  /* New parameter sets (a keyframe's): a new session if they changed. */
  if (sps != NULL && pps != NULL && sps_len <= sizeof d->sps && pps_len <= sizeof d->pps &&
      (d->session == NULL || sps_len != d->sps_len || pps_len != d->pps_len ||
       memcmp(sps, d->sps, sps_len) != 0 || memcmp(pps, d->pps, pps_len) != 0)) {
    memcpy(d->sps, sps, sps_len);
    d->sps_len = sps_len;
    memcpy(d->pps, pps, pps_len);
    d->pps_len = pps_len;
    if (start_session(d) != 0) return -1;
  }
  /* Nothing to show yet: still waiting for a keyframe, or no picture in this unit. */
  if (d->session == NULL || slices == 0) return 0;

  CMBlockBufferRef block = NULL;
  if (CMBlockBufferCreateWithMemoryBlock(kCFAllocatorDefault, d->sample, sample_len, kCFAllocatorNull,
                                         NULL, 0, sample_len, 0, &block) != kCMBlockBufferNoErr) {
    return -1;
  }
  CMSampleBufferRef sample = NULL;
  const size_t sizes[] = {sample_len};
  OSStatus made = CMSampleBufferCreateReady(kCFAllocatorDefault, block, d->format, 1, 0, NULL, 1,
                                            sizes, &sample);
  CFRelease(block);
  if (made != noErr) return -1;
  d->on_picture = on_picture;
  d->user = user;
  d->pictures = 0;
  /* Without kVTDecodeFrame_EnableAsynchronousDecompression: decoded before this returns. */
  VTDecodeInfoFlags info = 0;
  OSStatus decoded = VTDecompressionSessionDecodeFrame(d->session, sample, 0, NULL, &info);
  VTDecompressionSessionWaitForAsynchronousFrames(d->session);
  CFRelease(sample);
  d->on_picture = NULL;
  d->user = NULL;
  if (decoded == kVTInvalidSessionErr) {
    /* The session went away (the computer slept): the next keyframe starts a new one. */
    end_session(d);
    return 0;
  }
  return decoded == noErr ? d->pictures : -1;
}
