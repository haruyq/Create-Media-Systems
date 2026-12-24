// Captures audio on macOS (CoreAudio for microphones, ScreenCaptureKit for app/system loopback)
// and writes raw PCM (s16le, 48000 Hz, stereo) to stdout for Media Systems screen/sound sharing.
//   cms-screen-audio list
//   cms-screen-audio include <pid>
//   cms-screen-audio exclude <pid>
//   cms-screen-audio device <device uid>
//   cms-screen-audio window-pid <cg window id>
#import <AudioToolbox/AudioToolbox.h>
#import <CoreAudio/CoreAudio.h>
#import <CoreGraphics/CoreGraphics.h>
#import <CoreMedia/CoreMedia.h>
#import <Foundation/Foundation.h>
#import <ScreenCaptureKit/ScreenCaptureKit.h>

#include <algorithm>
#include <atomic>
#include <cmath>
#include <csignal>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <errno.h>
#include <libproc.h>
#include <string>
#include <thread>
#include <unistd.h>
#include <vector>

namespace {

constexpr uint32_t kRate = 48000;
constexpr uint32_t kChannels = 2;
constexpr size_t kFrameBytes = kChannels * 2;
constexpr size_t kChunkBytes = 480 * kFrameBytes; // 10 ms

[[noreturn]] void quit(int code, const char *why = nullptr) {
    static std::atomic<int> exiting{0};
    if (exiting.exchange(1)) {
        for (;;) pause();
    }
    if (why && *why) {
        std::fprintf(stderr, "%s\n", why);
        std::fflush(stderr);
    }
    _exit(code);
}

[[noreturn]] void fail(const char *why) { quit(1, why); }

bool writeAll(int fd, const void *data, size_t size) {
    const auto *p = static_cast<const uint8_t *>(data);
    while (size > 0) {
        ssize_t n = ::write(fd, p, size);
        if (n < 0) {
            if (errno == EINTR) continue;
            return false;
        }
        if (n == 0) return false;
        p += n;
        size -= static_cast<size_t>(n);
    }
    return true;
}

void watchStdin() {
    char buf[256];
    for (;;) {
        ssize_t n = ::read(STDIN_FILENO, buf, sizeof buf);
        if (n < 0 && errno == EINTR) continue;
        if (n <= 0) quit(0);
    }
}

std::string cfToStd(CFStringRef str) {
    if (!str) return "";
    NSString *ns = (__bridge NSString *)str;
    const char *utf8 = [ns UTF8String];
    return utf8 ? std::string(utf8) : "";
}

bool deviceHasInput(AudioDeviceID dev) {
    AudioObjectPropertyAddress addr = {
        kAudioDevicePropertyStreamConfiguration,
        kAudioDevicePropertyScopeInput,
        kAudioObjectPropertyElementMain
    };
    UInt32 size = 0;
    if (AudioObjectGetPropertyDataSize(dev, &addr, 0, nullptr, &size) != noErr || size == 0) return false;
    std::vector<uint8_t> buf(size);
    if (AudioObjectGetPropertyData(dev, &addr, 0, nullptr, &size, buf.data()) != noErr) return false;
    const auto *list = reinterpret_cast<const AudioBufferList *>(buf.data());
    UInt32 channels = 0;
    for (UInt32 i = 0; i < list->mNumberBuffers; ++i) {
        channels += list->mBuffers[i].mNumberChannels;
    }
    return channels > 0;
}

std::string deviceStringProp(AudioDeviceID dev, AudioObjectPropertySelector sel) {
    AudioObjectPropertyAddress addr = { sel, kAudioObjectPropertyScopeGlobal, kAudioObjectPropertyElementMain };
    CFStringRef val = nullptr;
    UInt32 size = sizeof(val);
    if (AudioObjectGetPropertyData(dev, &addr, 0, nullptr, &size, &val) != noErr || !val) return "";
    std::string out = cfToStd(val);
    CFRelease(val);
    return out;
}

int cmdList() {
    AudioObjectPropertyAddress addr = {
        kAudioHardwarePropertyDevices,
        kAudioObjectPropertyScopeGlobal,
        kAudioObjectPropertyElementMain
    };
    UInt32 size = 0;
    if (AudioObjectGetPropertyDataSize(kAudioObjectSystemObject, &addr, 0, nullptr, &size) != noErr)
        fail("Cannot list macOS audio devices");
    std::vector<AudioDeviceID> devs(size / sizeof(AudioDeviceID));
    if (AudioObjectGetPropertyData(kAudioObjectSystemObject, &addr, 0, nullptr, &size, devs.data()) != noErr)
        fail("Cannot list macOS audio devices");
    for (AudioDeviceID dev : devs) {
        if (!deviceHasInput(dev)) continue;
        std::string uid = deviceStringProp(dev, kAudioDevicePropertyDeviceUID);
        std::string name = deviceStringProp(dev, kAudioObjectPropertyName);
        if (uid.empty()) continue;
        if (name.empty()) name = uid;
        std::replace(name.begin(), name.end(), '\t', ' ');
        std::replace(name.begin(), name.end(), '\n', ' ');
        std::string line = uid + "\t" + name + "\n";
        if (!writeAll(STDOUT_FILENO, line.data(), line.size())) return 1;
    }
    return 0;
}

void onAudioQueueInput(void *, AudioQueueRef queue, AudioQueueBufferRef buffer,
                       const AudioTimeStamp *, UInt32, const AudioStreamPacketDescription *) {
    if (buffer->mAudioDataByteSize > 0) {
        if (!writeAll(STDOUT_FILENO, buffer->mAudioData, buffer->mAudioDataByteSize)) {
            quit(0);
        }
    }
    AudioQueueEnqueueBuffer(queue, buffer, 0, nullptr);
}

int cmdDevice(const char *uidStr) {
    std::thread(watchStdin).detach();
    AudioStreamBasicDescription fmt{};
    fmt.mSampleRate = kRate;
    fmt.mFormatID = kAudioFormatLinearPCM;
    fmt.mFormatFlags = kLinearPCMFormatFlagIsSignedInteger | kLinearPCMFormatFlagIsPacked;
    fmt.mBitsPerChannel = 16;
    fmt.mChannelsPerFrame = kChannels;
    fmt.mFramesPerPacket = 1;
    fmt.mBytesPerFrame = kFrameBytes;
    fmt.mBytesPerPacket = kFrameBytes;

    AudioQueueRef queue = nullptr;
    if (AudioQueueNewInput(&fmt, onAudioQueueInput, nullptr, nullptr, kCFRunLoopCommonModes, 0, &queue) != noErr || !queue)
        fail("Cannot open macOS audio capture queue");

    CFStringRef uid = CFStringCreateWithCString(kCFAllocatorDefault, uidStr, kCFStringEncodingUTF8);
    OSStatus setErr = AudioQueueSetProperty(queue, kAudioQueueProperty_CurrentDevice, &uid, sizeof(uid));
    CFRelease(uid);
    if (setErr != noErr) fail("No such capture device");

    for (int i = 0; i < 4; ++i) {
        AudioQueueBufferRef buf = nullptr;
        if (AudioQueueAllocateBuffer(queue, static_cast<UInt32>(kChunkBytes), &buf) != noErr)
            fail("Cannot allocate audio capture buffer");
        AudioQueueEnqueueBuffer(queue, buf, 0, nullptr);
    }
    if (AudioQueueStart(queue, nullptr) != noErr) fail("Cannot start macOS capture device");
    CFRunLoopRun();
    return 0;
}

bool isInProcessTree(pid_t candidate, pid_t root) {
    if (candidate <= 0 || root <= 0) return false;
    pid_t cur = candidate;
    for (int depth = 0; depth < 64 && cur > 1; ++depth) {
        if (cur == root) return true;
        struct proc_bsdinfo info{};
        if (proc_pidinfo(cur, PROC_PIDTBSDINFO, 0, &info, sizeof(info)) <= 0) break;
        pid_t ppid = static_cast<pid_t>(info.pbi_ppid);
        if (ppid <= 0 || ppid == cur) break;
        cur = ppid;
    }
    return cur == root;
}

pid_t parsePid(const char *s) {
    char *end = nullptr;
    long v = std::strtol(s, &end, 10);
    if (!*s || (end && *end) || v <= 0) fail("The process id must be a positive number");
    return static_cast<pid_t>(v);
}

int16_t floatToS16(float f) {
    if (!std::isfinite(f)) return 0;
    float clamped = std::clamp(f, -1.0f, 1.0f);
    return static_cast<int16_t>(std::lrintf(clamped * 32767.0f));
}

} // namespace

API_AVAILABLE(macos(13.0))
@interface CmsAudioOutput : NSObject <SCStreamOutput, SCStreamDelegate>
@end

@implementation CmsAudioOutput

- (void)stream:(SCStream *)stream didOutputSampleBuffer:(CMSampleBufferRef)sampleBuffer ofType:(SCStreamOutputType)type {
    (void)stream;
    if (type != SCStreamOutputTypeAudio) return;
    CMFormatDescriptionRef fmtDesc = CMSampleBufferGetFormatDescription(sampleBuffer);
    if (!fmtDesc) return;
    const AudioStreamBasicDescription *asbd = CMAudioFormatDescriptionGetStreamBasicDescription(fmtDesc);
    if (!asbd || asbd->mChannelsPerFrame == 0) return;

    CMItemCount frames = CMSampleBufferGetNumSamples(sampleBuffer);
    if (frames <= 0) return;

    size_t listSize = 0;
    CMSampleBufferGetAudioBufferListWithRetainedBlockBuffer(
        sampleBuffer, &listSize, nullptr, 0, nullptr, nullptr, 0, nullptr);
    if (listSize == 0) return;
    std::vector<uint8_t> listBuf(listSize);
    auto *abl = reinterpret_cast<AudioBufferList *>(listBuf.data());
    CMBlockBufferRef blockBuf = nullptr;
    OSStatus err = CMSampleBufferGetAudioBufferListWithRetainedBlockBuffer(
        sampleBuffer, nullptr, abl, listSize, nullptr, nullptr,
        kCMSampleBufferFlag_AudioBufferList_Assure16ByteAlignment, &blockBuf);
    if (err != noErr) return;

    bool isFloat = (asbd->mFormatFlags & kAudioFormatFlagIsFloat) != 0;
    bool nonInterleaved = (asbd->mFormatFlags & kAudioFormatFlagIsNonInterleaved) != 0;
    UInt32 ch = asbd->mChannelsPerFrame;
    std::vector<int16_t> out(static_cast<size_t>(frames) * 2, 0);

    if (isFloat && asbd->mBitsPerChannel == 32) {
        if (nonInterleaved && abl->mNumberBuffers >= 1) {
            const auto *l = static_cast<const float *>(abl->mBuffers[0].mData);
            const auto *r = abl->mNumberBuffers >= 2 ? static_cast<const float *>(abl->mBuffers[1].mData) : l;
            if (l && r) {
                for (CMItemCount i = 0; i < frames; ++i) {
                    out[static_cast<size_t>(i) * 2] = floatToS16(l[i]);
                    out[static_cast<size_t>(i) * 2 + 1] = floatToS16(r[i]);
                }
            }
        } else if (abl->mNumberBuffers >= 1 && abl->mBuffers[0].mData) {
            const auto *src = static_cast<const float *>(abl->mBuffers[0].mData);
            for (CMItemCount i = 0; i < frames; ++i) {
                float fl = src[static_cast<size_t>(i) * ch];
                float fr = ch >= 2 ? src[static_cast<size_t>(i) * ch + 1] : fl;
                out[static_cast<size_t>(i) * 2] = floatToS16(fl);
                out[static_cast<size_t>(i) * 2 + 1] = floatToS16(fr);
            }
        }
    } else if (!isFloat && asbd->mBitsPerChannel == 16) {
        if (nonInterleaved && abl->mNumberBuffers >= 1) {
            const auto *l = static_cast<const int16_t *>(abl->mBuffers[0].mData);
            const auto *r = abl->mNumberBuffers >= 2 ? static_cast<const int16_t *>(abl->mBuffers[1].mData) : l;
            if (l && r) {
                for (CMItemCount i = 0; i < frames; ++i) {
                    out[static_cast<size_t>(i) * 2] = l[i];
                    out[static_cast<size_t>(i) * 2 + 1] = r[i];
                }
            }
        } else if (abl->mNumberBuffers >= 1 && abl->mBuffers[0].mData) {
            const auto *src = static_cast<const int16_t *>(abl->mBuffers[0].mData);
            for (CMItemCount i = 0; i < frames; ++i) {
                int16_t sl = src[static_cast<size_t>(i) * ch];
                int16_t sr = ch >= 2 ? src[static_cast<size_t>(i) * ch + 1] : sl;
                out[static_cast<size_t>(i) * 2] = sl;
                out[static_cast<size_t>(i) * 2 + 1] = sr;
            }
        }
    }

    if (blockBuf) CFRelease(blockBuf);
    if (!writeAll(STDOUT_FILENO, out.data(), out.size() * sizeof(int16_t))) {
        quit(0);
    }
}

- (void)stream:(SCStream *)stream didStopWithError:(NSError *)error {
    (void)stream;
    const char *msg = error ? [[error localizedDescription] UTF8String] : "ScreenCaptureKit audio stream stopped";
    fail(msg ? msg : "ScreenCaptureKit audio stream stopped");
}

@end

namespace {

int cmdLoopback(pid_t targetPid, bool include) {
    if (kill(targetPid, 0) != 0 && errno == ESRCH) fail("No such process");
    if (@available(macOS 13.0, *)) {
        if ([SCShareableContent class] == nil) fail("Process audio capture requires macOS 13 or later");
        std::thread(watchStdin).detach();
        static SCStream *gStream = nil;
        static CmsAudioOutput *gOutput = nil;
        dispatch_queue_t q = dispatch_queue_create("org.haruyq.mediasystems.screen-audio", DISPATCH_QUEUE_SERIAL);
        [SCShareableContent getShareableContentExcludingDesktopWindows:NO
                                                  onScreenWindowsOnly:NO
                                                    completionHandler:^(SCShareableContent *content, NSError *error) {
            if (error || !content || content.displays.count == 0) {
                const char *msg = error ? [[error localizedDescription] UTF8String]
                                        : "Screen Recording permission is required for system/app audio capture";
                fail(msg ? msg : "Cannot access ScreenCaptureKit");
            }
            SCDisplay *display = content.displays.firstObject;
            NSMutableArray<SCRunningApplication *> *matched = [NSMutableArray array];
            for (SCRunningApplication *app in content.applications) {
                if (isInProcessTree(app.processID, targetPid)) {
                    [matched addObject:app];
                }
            }
            SCContentFilter *filter = nil;
            if (include) {
                if (matched.count == 0) fail("Target application not found for audio capture");
                filter = [[SCContentFilter alloc] initWithDisplay:display
                                            includingApplications:matched
                                                 exceptingWindows:@[]];
            } else {
                filter = [[SCContentFilter alloc] initWithDisplay:display
                                            excludingApplications:matched
                                                 exceptingWindows:@[]];
            }
            SCStreamConfiguration *cfg = [[SCStreamConfiguration alloc] init];
            cfg.capturesAudio = YES;
            cfg.excludesCurrentProcessAudio = !include;
            cfg.sampleRate = kRate;
            cfg.channelCount = kChannels;
            cfg.width = 2;
            cfg.height = 2;
            cfg.minimumFrameInterval = CMTimeMake(1, 1);

            gOutput = [[CmsAudioOutput alloc] init];
            gStream = [[SCStream alloc] initWithFilter:filter configuration:cfg delegate:gOutput];
            NSError *addErr = nil;
            if (![gStream addStreamOutput:gOutput type:SCStreamOutputTypeAudio sampleHandlerQueue:q error:&addErr]) {
                const char *msg = addErr ? [[addErr localizedDescription] UTF8String] : "Cannot attach audio stream output";
                fail(msg ? msg : "Cannot attach audio stream output");
            }
            [gStream startCaptureWithCompletionHandler:^(NSError *startErr) {
                if (startErr) {
                    const char *msg = [[startErr localizedDescription] UTF8String];
                    fail(msg ? msg : "Cannot start ScreenCaptureKit audio capture");
                }
            }];
        }];
        dispatch_main();
    } else {
        fail("Process audio capture requires macOS 13 or later");
    }
    return 0;
}

int cmdWindowPid(const char *idStr) {
    char *end = nullptr;
    unsigned long wid = std::strtoul(idStr, &end, 0);
    if (!*idStr || (end && *end) || wid == 0) return 1;
    CFArrayRef list = CGWindowListCopyWindowInfo(kCGWindowListOptionIncludingWindow, static_cast<CGWindowID>(wid));
    if (!list) return 1;
    int rc = 1;
    if (CFArrayGetCount(list) > 0) {
        auto *dict = static_cast<CFDictionaryRef>(CFArrayGetValueAtIndex(list, 0));
        auto *num = static_cast<CFNumberRef>(CFDictionaryGetValue(dict, kCGWindowOwnerPID));
        int pid = 0;
        if (num && CFNumberGetValue(num, kCFNumberIntType, &pid) && pid > 0) {
            std::printf("%d\n", pid);
            rc = 0;
        }
    }
    CFRelease(list);
    return rc;
}

} // namespace

int main(int argc, char **argv) {
    std::signal(SIGPIPE, SIG_IGN);
    @autoreleasepool {
        std::string cmd = argc >= 2 ? argv[1] : "";
        if (cmd == "list" && argc == 2) return cmdList();
        if (cmd == "device" && argc == 3) return cmdDevice(argv[2]);
        if (cmd == "include" && argc == 3) return cmdLoopback(parsePid(argv[2]), true);
        if (cmd == "exclude" && argc == 3) return cmdLoopback(parsePid(argv[2]), false);
        if (cmd == "window-pid" && argc == 3) return cmdWindowPid(argv[2]);
        fail("Usage: cms-screen-audio list | include <pid> | exclude <pid> | device <uid> | window-pid <id>");
    }
}
