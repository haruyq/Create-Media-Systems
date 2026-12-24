// Captures audio on Linux (PulseAudio / PipeWire via libpulse.so.0) and writes raw PCM
// (s16le, 48000 Hz, stereo) to stdout for Media Systems screen/sound sharing.
//   cms-screen-audio list
//   cms-screen-audio include <pid>
//   cms-screen-audio exclude <pid>
//   cms-screen-audio device <source name>
//   cms-screen-audio window-pid <x11 window id>
#include <pulse/pulseaudio.h>

#include <algorithm>
#include <atomic>
#include <chrono>
#include <csignal>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <deque>
#include <dlfcn.h>
#include <errno.h>
#include <fstream>
#include <map>
#include <mutex>
#include <string>
#include <thread>
#include <unistd.h>
#include <vector>

namespace {

constexpr uint32_t kRate = 48000;
constexpr uint8_t kChannels = 2;
constexpr size_t kFrameBytes = kChannels * 2;
constexpr size_t kChunkFrames = 480; // 10 ms
constexpr size_t kChunkBytes = kChunkFrames * kFrameBytes;
constexpr size_t kMaxBufferBytes = kChunkBytes * 6; // 60 ms drift cap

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

// Dynamic PulseAudio loader so the binary has no hard link-time dependency on libpulse.
struct Pulse {
    void *handle = nullptr;
    pa_threaded_mainloop *(*mainloop_new)() = nullptr;
    int (*mainloop_start)(pa_threaded_mainloop *) = nullptr;
    void (*mainloop_lock)(pa_threaded_mainloop *) = nullptr;
    void (*mainloop_unlock)(pa_threaded_mainloop *) = nullptr;
    void (*mainloop_wait)(pa_threaded_mainloop *) = nullptr;
    void (*mainloop_signal)(pa_threaded_mainloop *, int) = nullptr;
    pa_mainloop_api *(*mainloop_get_api)(pa_threaded_mainloop *) = nullptr;

    pa_context *(*context_new)(pa_mainloop_api *, const char *) = nullptr;
    void (*context_set_state_callback)(pa_context *, pa_context_notify_cb_t, void *) = nullptr;
    int (*context_connect)(pa_context *, const char *, pa_context_flags_t, const pa_spawn_api *) = nullptr;
    pa_context_state_t (*context_get_state)(const pa_context *) = nullptr;
    pa_operation *(*context_get_source_info_list)(pa_context *, pa_source_info_cb_t, void *) = nullptr;
    pa_operation *(*context_get_sink_input_info_list)(pa_context *, pa_sink_input_info_cb_t, void *) = nullptr;
    pa_operation *(*context_get_sink_input_info)(pa_context *, uint32_t, pa_sink_input_info_cb_t, void *) = nullptr;
    void (*context_set_subscribe_callback)(pa_context *, pa_context_subscribe_cb_t, void *) = nullptr;
    pa_operation *(*context_subscribe)(pa_context *, pa_subscription_mask_t, pa_context_success_cb_t, void *) = nullptr;

    void (*operation_unref)(pa_operation *) = nullptr;
    pa_operation_state_t (*operation_get_state)(const pa_operation *) = nullptr;

    const char *(*proplist_gets)(const pa_proplist *, const char *) = nullptr;

    pa_stream *(*stream_new)(pa_context *, const char *, const pa_sample_spec *, const pa_channel_map *) = nullptr;
    void (*stream_set_read_callback)(pa_stream *, pa_stream_request_cb_t, void *) = nullptr;
    void (*stream_set_state_callback)(pa_stream *, pa_stream_notify_cb_t, void *) = nullptr;
    int (*stream_set_monitor_stream)(pa_stream *, uint32_t) = nullptr;
    int (*stream_connect_record)(pa_stream *, const char *, const pa_buffer_attr *, pa_stream_flags_t) = nullptr;
    int (*stream_peek)(pa_stream *, const void **, size_t *) = nullptr;
    int (*stream_drop)(pa_stream *) = nullptr;
    int (*stream_disconnect)(pa_stream *) = nullptr;
    void (*stream_unref)(pa_stream *) = nullptr;
    pa_stream_state_t (*stream_get_state)(const pa_stream *) = nullptr;

    template <typename T>
    void load(T &fn, const char *name) {
        fn = reinterpret_cast<T>(dlsym(handle, name));
        if (!fn) fail("Installed libpulse.so.0 is missing required PulseAudio symbols");
    }

    void init() {
        handle = dlopen("libpulse.so.0", RTLD_LAZY);
        if (!handle) fail("Audio capture on Linux requires PulseAudio or PipeWire (libpulse.so.0)");
        load(mainloop_new, "pa_threaded_mainloop_new");
        load(mainloop_start, "pa_threaded_mainloop_start");
        load(mainloop_lock, "pa_threaded_mainloop_lock");
        load(mainloop_unlock, "pa_threaded_mainloop_unlock");
        load(mainloop_wait, "pa_threaded_mainloop_wait");
        load(mainloop_signal, "pa_threaded_mainloop_signal");
        load(mainloop_get_api, "pa_threaded_mainloop_get_api");
        load(context_new, "pa_context_new");
        load(context_set_state_callback, "pa_context_set_state_callback");
        load(context_connect, "pa_context_connect");
        load(context_get_state, "pa_context_get_state");
        load(context_get_source_info_list, "pa_context_get_source_info_list");
        load(context_get_sink_input_info_list, "pa_context_get_sink_input_info_list");
        load(context_get_sink_input_info, "pa_context_get_sink_input_info");
        load(context_set_subscribe_callback, "pa_context_set_subscribe_callback");
        load(context_subscribe, "pa_context_subscribe");
        load(operation_unref, "pa_operation_unref");
        load(operation_get_state, "pa_operation_get_state");
        load(proplist_gets, "pa_proplist_gets");
        load(stream_new, "pa_stream_new");
        load(stream_set_read_callback, "pa_stream_set_read_callback");
        load(stream_set_state_callback, "pa_stream_set_state_callback");
        load(stream_set_monitor_stream, "pa_stream_set_monitor_stream");
        load(stream_connect_record, "pa_stream_connect_record");
        load(stream_peek, "pa_stream_peek");
        load(stream_drop, "pa_stream_drop");
        load(stream_disconnect, "pa_stream_disconnect");
        load(stream_unref, "pa_stream_unref");
        load(stream_get_state, "pa_stream_get_state");
    }
};

Pulse pa;
pa_threaded_mainloop *g_loop = nullptr;
pa_context *g_ctx = nullptr;

void onContextState(pa_context *c, void *) {
    pa_context_state_t st = pa.context_get_state(c);
    if (st == PA_CONTEXT_READY || st == PA_CONTEXT_FAILED || st == PA_CONTEXT_TERMINATED) {
        pa.mainloop_signal(g_loop, 0);
    }
}

void connectPulse() {
    pa.init();
    g_loop = pa.mainloop_new();
    if (!g_loop) fail("Cannot create PulseAudio mainloop");
    g_ctx = pa.context_new(pa.mainloop_get_api(g_loop), "Media Systems");
    if (!g_ctx) fail("Cannot create PulseAudio context");
    pa.context_set_state_callback(g_ctx, onContextState, nullptr);
    pa.mainloop_lock(g_loop);
    if (pa.mainloop_start(g_loop) < 0) fail("Cannot start PulseAudio mainloop");
    if (pa.context_connect(g_ctx, nullptr, PA_CONTEXT_NOFLAGS, nullptr) < 0)
        fail("Cannot connect to PulseAudio/PipeWire");
    for (;;) {
        pa_context_state_t st = pa.context_get_state(g_ctx);
        if (st == PA_CONTEXT_READY) break;
        if (st == PA_CONTEXT_FAILED || st == PA_CONTEXT_TERMINATED)
            fail("Cannot connect to PulseAudio/PipeWire");
        pa.mainloop_wait(g_loop);
    }
    pa.mainloop_unlock(g_loop);
}

void waitOp(pa_operation *op) {
    if (!op) return;
    while (pa.operation_get_state(op) == PA_OPERATION_RUNNING) {
        pa.mainloop_wait(g_loop);
    }
    pa.operation_unref(op);
}

// ---- list ----
struct ListResult {
    std::vector<std::pair<std::string, std::string>> sources;
};

void onSourceInfo(pa_context *, const pa_source_info *info, int eol, void *userdata) {
    if (eol) {
        pa.mainloop_signal(g_loop, 0);
        return;
    }
    if (!info || info->monitor_of_sink != PA_INVALID_INDEX) return;
    auto *res = static_cast<ListResult *>(userdata);
    std::string id = info->name ? info->name : "";
    std::string desc = (info->description && *info->description) ? info->description : id;
    if (!id.empty()) {
        std::replace(desc.begin(), desc.end(), '\t', ' ');
        std::replace(desc.begin(), desc.end(), '\n', ' ');
        res->sources.emplace_back(std::move(id), std::move(desc));
    }
}

int cmdList() {
    connectPulse();
    ListResult res;
    pa.mainloop_lock(g_loop);
    pa_operation *op = pa.context_get_source_info_list(g_ctx, onSourceInfo, &res);
    waitOp(op);
    pa.mainloop_unlock(g_loop);
    for (const auto &[id, desc] : res.sources) {
        std::string line = id + "\t" + desc + "\n";
        if (!writeAll(STDOUT_FILENO, line.data(), line.size())) return 1;
    }
    return 0;
}

// ---- device ----
void onDeviceRead(pa_stream *s, size_t, void *) {
    for (;;) {
        const void *data = nullptr;
        size_t bytes = 0;
        if (pa.stream_peek(s, &data, &bytes) < 0 || bytes == 0) break;
        bool ok = true;
        if (data) {
            ok = writeAll(STDOUT_FILENO, data, bytes);
        } else {
            static const uint8_t zeros[kChunkBytes]{};
            size_t left = bytes;
            while (ok && left > 0) {
                size_t n = std::min(left, sizeof zeros);
                ok = writeAll(STDOUT_FILENO, zeros, n);
                left -= n;
            }
        }
        pa.stream_drop(s);
        if (!ok) quit(0);
    }
}

void onDeviceState(pa_stream *s, void *) {
    pa_stream_state_t st = pa.stream_get_state(s);
    if (st == PA_STREAM_READY) {
        pa.mainloop_signal(g_loop, 0);
    } else if (st == PA_STREAM_FAILED || st == PA_STREAM_TERMINATED) {
        pa.mainloop_signal(g_loop, 0);
        fail("Capture device stopped");
    }
}

int cmdDevice(const char *sourceName) {
    connectPulse();
    std::thread(watchStdin).detach();
    pa_sample_spec ss{};
    ss.format = PA_SAMPLE_S16LE;
    ss.rate = kRate;
    ss.channels = kChannels;
    pa_buffer_attr attr{};
    attr.maxlength = static_cast<uint32_t>(-1);
    attr.fragsize = static_cast<uint32_t>(kChunkBytes);

    pa.mainloop_lock(g_loop);
    pa_stream *s = pa.stream_new(g_ctx, "capture", &ss, nullptr);
    if (!s) fail("Cannot create capture stream");
    pa.stream_set_state_callback(s, onDeviceState, nullptr);
    pa.stream_set_read_callback(s, onDeviceRead, nullptr);
    if (pa.stream_connect_record(s, sourceName, &attr, PA_STREAM_ADJUST_LATENCY) < 0)
        fail("Cannot open capture device");
    for (;;) {
        pa_stream_state_t st = pa.stream_get_state(s);
        if (st == PA_STREAM_READY) break;
        if (st == PA_STREAM_FAILED || st == PA_STREAM_TERMINATED)
            fail("Cannot open capture device");
        pa.mainloop_wait(g_loop);
    }
    pa.mainloop_unlock(g_loop);
    for (;;) pause();
}

// ---- include / exclude (per-process-tree sink-input monitoring) ----
pid_t parentPid(pid_t pid) {
    std::ifstream in("/proc/" + std::to_string(pid) + "/stat");
    if (!in) return 0;
    std::string line;
    std::getline(in, line);
    size_t rparen = line.rfind(')');
    if (rparen == std::string::npos || rparen + 2 >= line.size()) return 0;
    const char *rest = line.c_str() + rparen + 2;
    char state = 0;
    long ppid = 0;
    if (std::sscanf(rest, "%c %ld", &state, &ppid) == 2 && ppid > 0) {
        return static_cast<pid_t>(ppid);
    }
    return 0;
}

bool isInProcessTree(pid_t candidate, pid_t root) {
    if (candidate <= 0 || root <= 0) return false;
    pid_t cur = candidate;
    for (int depth = 0; depth < 64 && cur > 1; ++depth) {
        if (cur == root) return true;
        pid_t ppid = parentPid(cur);
        if (ppid <= 0 || ppid == cur) break;
        cur = ppid;
    }
    return cur == root;
}

struct MonitorStream {
    uint32_t index = 0;
    pa_stream *stream = nullptr;
    std::deque<uint8_t> pcm;
};

struct LoopbackState {
    pid_t targetPid = 0;
    bool include = true;
    std::mutex mu;
    std::map<uint32_t, MonitorStream *> streams;
};

LoopbackState g_lb;

void onMonitorRead(pa_stream *s, size_t, void *userdata) {
    auto *ms = static_cast<MonitorStream *>(userdata);
    for (;;) {
        const void *data = nullptr;
        size_t bytes = 0;
        if (pa.stream_peek(s, &data, &bytes) < 0 || bytes == 0) break;
        {
            std::lock_guard<std::mutex> lock(g_lb.mu);
            if (data) {
                const auto *p = static_cast<const uint8_t *>(data);
                ms->pcm.insert(ms->pcm.end(), p, p + bytes);
            } else {
                ms->pcm.insert(ms->pcm.end(), bytes, 0);
            }
            if (ms->pcm.size() > kMaxBufferBytes) {
                size_t drop = (ms->pcm.size() - kMaxBufferBytes) & ~static_cast<size_t>(kFrameBytes - 1);
                ms->pcm.erase(ms->pcm.begin(), ms->pcm.begin() + static_cast<ptrdiff_t>(drop));
            }
        }
        pa.stream_drop(s);
    }
}

void detachSinkInput(uint32_t idx) {
    MonitorStream *ms = nullptr;
    {
        std::lock_guard<std::mutex> lock(g_lb.mu);
        auto it = g_lb.streams.find(idx);
        if (it == g_lb.streams.end()) return;
        ms = it->second;
        g_lb.streams.erase(it);
    }
    if (ms->stream) {
        pa.stream_set_read_callback(ms->stream, nullptr, nullptr);
        pa.stream_disconnect(ms->stream);
        pa.stream_unref(ms->stream);
    }
    delete ms;
}

void handleSinkInput(pa_context *c, const pa_sink_input_info *info, int eol, void *) {
    if (eol || !info) return;
    pid_t spid = 0;
    if (info->proplist) {
        const char *pidStr = pa.proplist_gets(info->proplist, PA_PROP_APPLICATION_PROCESS_ID);
        if (pidStr && *pidStr) spid = static_cast<pid_t>(std::strtol(pidStr, nullptr, 10));
    }
    // Never monitor our own streams if any ever appear.
    if (spid == ::getpid()) return;
    bool inTree = isInProcessTree(spid, g_lb.targetPid);
    bool want = g_lb.include ? inTree : !inTree;
    if (!want) {
        detachSinkInput(info->index);
        return;
    }
    {
        std::lock_guard<std::mutex> lock(g_lb.mu);
        if (g_lb.streams.count(info->index)) return;
    }
    pa_sample_spec ss{};
    ss.format = PA_SAMPLE_S16LE;
    ss.rate = kRate;
    ss.channels = kChannels;
    pa_buffer_attr attr{};
    attr.maxlength = static_cast<uint32_t>(-1);
    attr.fragsize = static_cast<uint32_t>(kChunkBytes);

    pa_stream *s = pa.stream_new(c, "loopback", &ss, nullptr);
    if (!s) return;
    if (pa.stream_set_monitor_stream(s, info->index) < 0) {
        pa.stream_unref(s);
        return;
    }
    auto *ms = new MonitorStream{info->index, s, {}};
    pa.stream_set_read_callback(s, onMonitorRead, ms);
    {
        std::lock_guard<std::mutex> lock(g_lb.mu);
        g_lb.streams[info->index] = ms;
    }
    if (pa.stream_connect_record(s, nullptr, &attr, PA_STREAM_ADJUST_LATENCY) < 0) {
        detachSinkInput(info->index);
    }
}

void onSubscribe(pa_context *c, pa_subscription_event_type_t type, uint32_t idx, void *) {
    if ((type & PA_SUBSCRIPTION_EVENT_FACILITY_MASK) != PA_SUBSCRIPTION_EVENT_SINK_INPUT) return;
    auto opType = type & PA_SUBSCRIPTION_EVENT_TYPE_MASK;
    if (opType == PA_SUBSCRIPTION_EVENT_REMOVE) {
        detachSinkInput(idx);
    } else if (opType == PA_SUBSCRIPTION_EVENT_NEW || opType == PA_SUBSCRIPTION_EVENT_CHANGE) {
        pa_operation *op = pa.context_get_sink_input_info(c, idx, handleSinkInput, nullptr);
        if (op) pa.operation_unref(op);
    }
}

void mixLoop() {
    std::vector<int32_t> sum(kChunkFrames * kChannels);
    std::vector<uint8_t> out(kChunkBytes);
    auto next = std::chrono::steady_clock::now();
    for (;;) {
        next += std::chrono::milliseconds(10);
        std::this_thread::sleep_until(next);
        std::fill(sum.begin(), sum.end(), 0);
        {
            std::lock_guard<std::mutex> lock(g_lb.mu);
            for (auto &[idx, ms] : g_lb.streams) {
                if (ms->pcm.size() < kChunkBytes) continue;
                for (size_t i = 0; i < sum.size(); ++i) {
                    uint8_t lo = ms->pcm[i * 2];
                    uint8_t hi = ms->pcm[i * 2 + 1];
                    int16_t sample = static_cast<int16_t>(static_cast<uint16_t>(lo) | (static_cast<uint16_t>(hi) << 8));
                    sum[i] += sample;
                }
                ms->pcm.erase(ms->pcm.begin(), ms->pcm.begin() + static_cast<ptrdiff_t>(kChunkBytes));
            }
        }
        for (size_t i = 0; i < sum.size(); ++i) {
            int32_t v = std::clamp(sum[i], -32768, 32767);
            out[i * 2] = static_cast<uint8_t>(v & 0xff);
            out[i * 2 + 1] = static_cast<uint8_t>((v >> 8) & 0xff);
        }
        if (!writeAll(STDOUT_FILENO, out.data(), out.size())) quit(0);
    }
}

pid_t parsePid(const char *s) {
    char *end = nullptr;
    long v = std::strtol(s, &end, 10);
    if (!*s || (end && *end) || v <= 0) fail("The process id must be a positive number");
    return static_cast<pid_t>(v);
}

int cmdLoopback(pid_t pid, bool include) {
    if (kill(pid, 0) != 0 && errno == ESRCH) fail("No such process");
    g_lb.targetPid = pid;
    g_lb.include = include;
    connectPulse();
    std::thread(watchStdin).detach();
    pa.mainloop_lock(g_loop);
    pa.context_set_subscribe_callback(g_ctx, onSubscribe, nullptr);
    pa_operation *sub = pa.context_subscribe(g_ctx, PA_SUBSCRIPTION_MASK_SINK_INPUT, nullptr, nullptr);
    if (sub) pa.operation_unref(sub);
    pa_operation *listOp = pa.context_get_sink_input_info_list(g_ctx, handleSinkInput, nullptr);
    if (listOp) pa.operation_unref(listOp);
    pa.mainloop_unlock(g_loop);
    mixLoop();
    return 0;
}

// ---- window-pid (X11 _NET_WM_PID via dlopen libX11.so.6) ----
int cmdWindowPid(const char *idStr) {
    char *end = nullptr;
    unsigned long wid = std::strtoul(idStr, &end, 0);
    if (!*idStr || (end && *end) || wid == 0) return 1;
    void *x11 = dlopen("libX11.so.6", RTLD_LAZY);
    if (!x11) return 1;
    using Display = void;
    using Atom = unsigned long;
    auto openDisplay = reinterpret_cast<Display *(*)(const char *)>(dlsym(x11, "XOpenDisplay"));
    auto closeDisplay = reinterpret_cast<int (*)(Display *)>(dlsym(x11, "XCloseDisplay"));
    auto internAtom = reinterpret_cast<Atom (*)(Display *, const char *, int)>(dlsym(x11, "XInternAtom"));
    auto getProp = reinterpret_cast<int (*)(Display *, unsigned long, Atom, long, long, int, Atom, Atom *, int *,
                                            unsigned long *, unsigned long *, unsigned char **)>(dlsym(x11, "XGetWindowProperty"));
    auto xFree = reinterpret_cast<int (*)(void *)>(dlsym(x11, "XFree"));
    if (!openDisplay || !closeDisplay || !internAtom || !getProp || !xFree) return 1;
    Display *dpy = openDisplay(nullptr);
    if (!dpy) return 1;
    Atom atom = internAtom(dpy, "_NET_WM_PID", 1);
    int rc = 1;
    if (atom != 0) {
        Atom actualType = 0;
        int actualFormat = 0;
        unsigned long nitems = 0, bytesAfter = 0;
        unsigned char *prop = nullptr;
        if (getProp(dpy, wid, atom, 0, 1, 0, 6 /* XA_CARDINAL */, &actualType, &actualFormat, &nitems, &bytesAfter, &prop) == 0
                && prop && nitems >= 1 && actualFormat == 32) {
            unsigned long pid = *reinterpret_cast<unsigned long *>(prop);
            if (pid > 0) {
                std::printf("%lu\n", pid);
                rc = 0;
            }
        }
        if (prop) xFree(prop);
    }
    closeDisplay(dpy);
    return rc;
}

} // namespace

int main(int argc, char **argv) {
    std::signal(SIGPIPE, SIG_IGN);
    std::string cmd = argc >= 2 ? argv[1] : "";
    if (cmd == "list" && argc == 2) return cmdList();
    if (cmd == "device" && argc == 3) return cmdDevice(argv[2]);
    if (cmd == "include" && argc == 3) return cmdLoopback(parsePid(argv[2]), true);
    if (cmd == "exclude" && argc == 3) return cmdLoopback(parsePid(argv[2]), false);
    if (cmd == "window-pid" && argc == 3) return cmdWindowPid(argv[2]);
    fail("Usage: cms-screen-audio list | include <pid> | exclude <pid> | device <source> | window-pid <id>");
}
