// The camera in desktop calls on macOS: AVFoundation, frames as NV12 (4:2:0, video range) handed
// to a callback on the capture's own serial queue. nokhwa's AVFoundation backend labels every
// frame as grey and maps the formats wrongly, so the macOS build uses this instead. See
// camera_mac.rs. Built with ARC.

#import <AVFoundation/AVFoundation.h>
#import <CoreMedia/CoreMedia.h>
#import <CoreVideo/CoreVideo.h>
#include <stdint.h>
#include <string.h>

typedef void (*EstCameraFrame)(void *user, const uint8_t *y, int stride_y, const uint8_t *uv,
                               int stride_uv, int width, int height);

@interface EstCameraDelegate : NSObject <AVCaptureVideoDataOutputSampleBufferDelegate>
@property(nonatomic) EstCameraFrame onFrame;
@property(nonatomic) void *user;
@end

@implementation EstCameraDelegate
- (void)captureOutput:(AVCaptureOutput *)output
    didOutputSampleBuffer:(CMSampleBufferRef)sample
           fromConnection:(AVCaptureConnection *)connection {
  CVImageBufferRef image = CMSampleBufferGetImageBuffer(sample);
  if (image == NULL || CVPixelBufferGetPlaneCount(image) < 2) return;
  if (CVPixelBufferLockBaseAddress(image, kCVPixelBufferLock_ReadOnly) != kCVReturnSuccess) return;
  self.onFrame(self.user, CVPixelBufferGetBaseAddressOfPlane(image, 0),
               (int)CVPixelBufferGetBytesPerRowOfPlane(image, 0),
               CVPixelBufferGetBaseAddressOfPlane(image, 1),
               (int)CVPixelBufferGetBytesPerRowOfPlane(image, 1), (int)CVPixelBufferGetWidth(image),
               (int)CVPixelBufferGetHeight(image));
  CVPixelBufferUnlockBaseAddress(image, kCVPixelBufferLock_ReadOnly);
}
@end

typedef struct EstCamera {
  void *session;   // AVCaptureSession, retained
  void *delegate;  // EstCameraDelegate, retained
  void *queue;     // the delegate's dispatch queue, retained
} EstCamera;

static void set_error(char *error, size_t len, NSString *message) {
  if (error == NULL || len == 0) return;
  const char *text = message.UTF8String;
  strlcpy(error, text != NULL ? text : "", len);
}

// The built-in camera, then cameras plugged in (and an iPhone's, on macOS 14 and later).
static NSArray<AVCaptureDevice *> *cameras(void) {
  NSMutableArray<AVCaptureDeviceType> *types =
      [NSMutableArray arrayWithObject:AVCaptureDeviceTypeBuiltInWideAngleCamera];
  if (@available(macOS 14.0, *)) {
    [types addObject:AVCaptureDeviceTypeExternal];
    [types addObject:AVCaptureDeviceTypeContinuityCamera];
  } else {
#pragma clang diagnostic push
#pragma clang diagnostic ignored "-Wdeprecated-declarations"
    [types addObject:AVCaptureDeviceTypeExternalUnknown];
#pragma clang diagnostic pop
  }
  return [AVCaptureDeviceDiscoverySession
             discoverySessionWithDeviceTypes:types
                                   mediaType:AVMediaTypeVideo
                                    position:AVCaptureDevicePositionUnspecified]
      .devices;
}

// Whether Estuary may use the camera, asking the first time (macOS shows its question; this
// waits up to two minutes for the answer).
static BOOL allowed(char *error, size_t error_len) {
  AVAuthorizationStatus status = [AVCaptureDevice authorizationStatusForMediaType:AVMediaTypeVideo];
  if (status == AVAuthorizationStatusNotDetermined) {
    dispatch_semaphore_t answered = dispatch_semaphore_create(0);
    __block BOOL granted = NO;
    [AVCaptureDevice requestAccessForMediaType:AVMediaTypeVideo
                             completionHandler:^(BOOL ok) {
                               granted = ok;
                               dispatch_semaphore_signal(answered);
                             }];
    if (dispatch_semaphore_wait(answered, dispatch_time(DISPATCH_TIME_NOW, 120 * NSEC_PER_SEC)) != 0) {
      set_error(error, error_len, @"macOS is still asking whether Estuary may use the camera");
      return NO;
    }
    status = granted ? AVAuthorizationStatusAuthorized : AVAuthorizationStatusDenied;
  }
  if (status == AVAuthorizationStatusAuthorized) return YES;
  set_error(error, error_len,
            @"Estuary isn't allowed to use the camera: allow it in System Settings › Privacy & "
            @"Security › Camera");
  return NO;
}

int est_camera_count(void) {
  @autoreleasepool {
    return (int)cameras().count;
  }
}

// Opens camera `index` (of est_camera_count) at about `width` × `height`; `on_frame` gets each
// frame until est_camera_close. NULL on failure, with the reason in `error`.
EstCamera *est_camera_open(int index, int width, int height, EstCameraFrame on_frame, void *user,
                           char *error, size_t error_len) {
  @autoreleasepool {
    if (!allowed(error, error_len)) return NULL;
    NSArray<AVCaptureDevice *> *list = cameras();
    if (index < 0 || (NSUInteger)index >= list.count) {
      set_error(error, error_len, @"there's no camera to use");
      return NULL;
    }
    NSError *failure = nil;
    AVCaptureDeviceInput *input = [AVCaptureDeviceInput deviceInputWithDevice:list[index]
                                                                        error:&failure];
    if (input == nil) {
      set_error(error, error_len,
                [NSString stringWithFormat:@"the camera can't start: %@",
                                           failure.localizedDescription]);
      return NULL;
    }
    AVCaptureSession *session = [[AVCaptureSession alloc] init];
    [session beginConfiguration];
    AVCaptureSessionPreset preset = (width >= 1280 && height >= 720)
                                        ? AVCaptureSessionPreset1280x720
                                        : AVCaptureSessionPreset640x480;
    if ([session canSetSessionPreset:preset]) session.sessionPreset = preset;
    AVCaptureVideoDataOutput *output = [[AVCaptureVideoDataOutput alloc] init];
    output.videoSettings = @{
      (id)kCVPixelBufferPixelFormatTypeKey : @(kCVPixelFormatType_420YpCbCr8BiPlanarVideoRange)
    };
    output.alwaysDiscardsLateVideoFrames = YES;
    EstCameraDelegate *delegate = [[EstCameraDelegate alloc] init];
    delegate.onFrame = on_frame;
    delegate.user = user;
    dispatch_queue_t queue = dispatch_queue_create("chat.estuary.camera", DISPATCH_QUEUE_SERIAL);
    [output setSampleBufferDelegate:delegate queue:queue];
    if (![session canAddInput:input] || ![session canAddOutput:output]) {
      [session commitConfiguration];
      set_error(error, error_len, @"the camera can't be used for a call");
      return NULL;
    }
    [session addInput:input];
    [session addOutput:output];
    [session commitConfiguration];
    [session startRunning];
    if (!session.isRunning) {
      [output setSampleBufferDelegate:nil queue:NULL];
      set_error(error, error_len, @"the camera can't start");
      return NULL;
    }
    EstCamera *camera = calloc(1, sizeof *camera);
    if (camera == NULL) {
      [session stopRunning];
      [output setSampleBufferDelegate:nil queue:NULL];
      dispatch_sync(queue, ^{});
      set_error(error, error_len, @"out of memory");
      return NULL;
    }
    camera->session = (void *)CFBridgingRetain(session);
    camera->delegate = (void *)CFBridgingRetain(delegate);
    camera->queue = (void *)CFBridgingRetain(queue);
    return camera;
  }
}

// Stops the camera. A frame being handed over finishes first; none come after this returns.
void est_camera_close(EstCamera *camera) {
  if (camera == NULL) return;
  @autoreleasepool {
    AVCaptureSession *session = CFBridgingRelease(camera->session);
    EstCameraDelegate *delegate = CFBridgingRelease(camera->delegate);
    dispatch_queue_t queue = CFBridgingRelease(camera->queue);
    [session stopRunning];
    for (AVCaptureOutput *output in session.outputs) {
      if ([output isKindOfClass:[AVCaptureVideoDataOutput class]]) {
        [(AVCaptureVideoDataOutput *)output setSampleBufferDelegate:nil queue:NULL];
      }
    }
    dispatch_sync(queue, ^{});
    (void)delegate;
  }
  free(camera);
}
