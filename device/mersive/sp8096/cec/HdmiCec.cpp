/*
 * Copyright (C) 2026 The OpenPod Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Native android.hardware.tv.cec@1.0 HAL for Mersive Solstice Pod Gen3 (SP8096).
 * Bridges Android TV HdmiControlService directly to Qualcomm mdss_hdmi_cec sysfs
 * (/sys/devices/virtual/graphics/fb1/cec/*), enabling native One-Touch Play,
 * two-way Standby, and AVR System Audio Control / Volume over HDMI-CEC.
 *
 * From OpenPod-Android upstream (0789c79) with SP8096 fixes (from pod-cec-daemon v2):
 *  - addLogicalAddress reopens the RX gate (clear_logical_addr=0) before setting the address
 *  - hot-plug from /sys/class/switch/hdmi/state; fb1/connected logs pr_err on every read
 *  - sysfs ownership for the system user comes from the service .rc (on early-boot)
 *  - CEC enable is retried until the kernel accepts it, and re-done when a send is refused
 *    with EPERM ("CEC is not configed"); a failed enable left CEC dead after a reboot
 *  - received frames preserve exact kernel frame_size operands (do not strip valid 0x00)
 *  - rd_msg reads into a full page buffer so back-to-back queued CEC messages are not dropped
 */

#define LOG_TAG "android.hardware.tv.cec@1.0-service.sp8096"

#include <android/hardware/tv/cec/1.0/IHdmiCec.h>
#include <hidl/HidlTransportSupport.h>
#include <log/log.h>

#include <atomic>
#include <cstring>
#include <errno.h>
#include <fcntl.h>
#include <mutex>
#include <poll.h>
#include <stdlib.h>
#include <string>
#include <thread>
#include <unistd.h>

using android::sp;
using android::hardware::Return;
using android::hardware::Void;
using android::hardware::hidl_vec;
using android::hardware::configureRpcThreadpool;
using android::hardware::joinRpcThreadpool;
using android::hardware::tv::cec::V1_0::CecDeviceType;
using android::hardware::tv::cec::V1_0::CecLogicalAddress;
using android::hardware::tv::cec::V1_0::CecMessage;
using android::hardware::tv::cec::V1_0::HdmiPortInfo;
using android::hardware::tv::cec::V1_0::HdmiPortType;
using android::hardware::tv::cec::V1_0::HotplugEvent;
using android::hardware::tv::cec::V1_0::IHdmiCec;
using android::hardware::tv::cec::V1_0::IHdmiCecCallback;
using android::hardware::tv::cec::V1_0::OptionKey;
using android::hardware::tv::cec::V1_0::Result;
using android::hardware::tv::cec::V1_0::SendMessageResult;

namespace {

constexpr const char* kCecBase = "/sys/devices/virtual/graphics/fb1/cec";
constexpr const char* kCecPaPath = "/sys/devices/virtual/graphics/fb1/pa";
constexpr const char* kFbConnectedPath = "/sys/class/graphics/fb1/connected";
constexpr const char* kFbHpdPath = "/sys/class/graphics/fb1/hpd";
constexpr const char* kHdmiSwitchPath = "/sys/class/switch/hdmi/state";
constexpr uint32_t kCecVersion14 = 0x05;
constexpr uint32_t kVendorId = 0x001582;

struct mdss_cec_msg {
    uint8_t sender_id;
    uint8_t recvr_id;
    uint8_t opcode;
    uint8_t operand[14];
    uint8_t frame_size;
    uint8_t retransmit;
};

int writeSysfs(const std::string& path, const std::string& val) {
    int fd = open(path.c_str(), O_WRONLY);
    if (fd < 0) return -errno;
    ssize_t n = write(fd, val.c_str(), val.size());
    close(fd);
    return (n < 0) ? -errno : 0;
}

uint16_t readPhysicalAddress() {
    char buf[32] = {0};
    int fd = open(kCecPaPath, O_RDONLY);
    if (fd < 0) return 0x1000;
    ssize_t n = read(fd, buf, sizeof(buf) - 1);
    close(fd);
    if (n <= 0) return 0x1000;
    unsigned long v = strtoul(buf, nullptr, 10);
    return (v > 0 && v <= 0xFFFF) ? static_cast<uint16_t>(v) : 0x1000;
}

bool readSwitchConnected() {
    char buf[8] = {0};
    int fd = open(kHdmiSwitchPath, O_RDONLY);
    if (fd < 0) fd = open(kFbConnectedPath, O_RDONLY);
    if (fd < 0) return false;
    ssize_t n = read(fd, buf, sizeof(buf) - 1);
    close(fd);
    return (n > 0 && buf[0] == '1');
}

bool readFbHpdPowered() {
    char buf[8] = {0};
    int fd = open(kFbHpdPath, O_RDONLY);
    if (fd < 0) return false;
    ssize_t n = read(fd, buf, sizeof(buf) - 1);
    close(fd);
    return (n > 0 && buf[0] == '1');
}

class Sp8096HdmiCec : public IHdmiCec {
public:
    Sp8096HdmiCec() : mRunning(true), mEnabled(true), mSystemControl(true) {
        mCecOn = (writeSysfs(std::string(kCecBase) + "/enable", "1") == 0);
        mRxThread = std::thread(&Sp8096HdmiCec::rxLoop, this);
    }

    ~Sp8096HdmiCec() override {
        mRunning = false;
        if (mRxThread.joinable()) mRxThread.join();
    }

    Return<Result> addLogicalAddress(CecLogicalAddress addr) override {
        int val = static_cast<int>(addr);
        if (val < 0 || val >= 15) return Result::FAILURE_INVALID_ARGS;
        // mdss_hdmi_cec drops RX while clear_logical_addr=1 (set by clearLogicalAddress)
        writeSysfs(std::string(kCecBase) + "/clear_logical_addr", "0");
        int rc = writeSysfs(std::string(kCecBase) + "/logical_addr", std::to_string(val));
        return (rc == 0) ? Result::SUCCESS : Result::FAILURE_UNKNOWN;
    }

    Return<void> clearLogicalAddress() override {
        writeSysfs(std::string(kCecBase) + "/clear_logical_addr", "1");
        return Void();
    }

    Return<void> getPhysicalAddress(getPhysicalAddress_cb _hidl_cb) override {
        _hidl_cb(Result::SUCCESS, readPhysicalAddress());
        return Void();
    }

    Return<SendMessageResult> sendMessage(const CecMessage& message) override {
        if (!mEnabled) return SendMessageResult::FAIL;
        mdss_cec_msg m{};
        m.sender_id = static_cast<uint8_t>(message.initiator);
        m.recvr_id = static_cast<uint8_t>(message.destination);
        size_t bodyLen = message.body.size();
        if (bodyLen == 0) {
            m.frame_size = 1; // Polling message
        } else {
            m.opcode = message.body[0];
            size_t opLen = (bodyLen > 1) ? std::min<size_t>(bodyLen - 1, 14) : 0;
            if (opLen > 0) memcpy(m.operand, &message.body[1], opLen);
            m.frame_size = static_cast<uint8_t>(2 + opLen);
        }
        m.retransmit = 0;

        int fd = open((std::string(kCecBase) + "/wr_msg").c_str(), O_WRONLY);
        if (fd < 0) return SendMessageResult::FAIL;
        ssize_t n = write(fd, &m, sizeof(m));
        int err = errno;
        close(fd);
        if (n < 0 && err == EPERM) {
            // Kernel CEC disabled ("CEC is not configed"): re-enable and retry once
            if (writeSysfs(std::string(kCecBase) + "/enable", "1") == 0) {
                mCecOn = true;
                fd = open((std::string(kCecBase) + "/wr_msg").c_str(), O_WRONLY);
                if (fd >= 0) {
                    n = write(fd, &m, sizeof(m));
                    err = errno;
                    close(fd);
                } else {
                    return SendMessageResult::FAIL;
                }
            }
        }
        if (n == static_cast<ssize_t>(sizeof(m))) return SendMessageResult::SUCCESS;
        if (n >= 0) return SendMessageResult::FAIL;
        if (err == EBUSY || err == EAGAIN) return SendMessageResult::BUSY;
        if (err == ENXIO) return SendMessageResult::NACK;
        return SendMessageResult::FAIL;
    }

    Return<void> setCallback(const sp<IHdmiCecCallback>& callback) override {
        std::lock_guard<std::mutex> lock(mCbMutex);
        mCallback = callback;
        return Void();
    }

    Return<int32_t> getCecVersion() override {
        return static_cast<int32_t>(kCecVersion14);
    }

    Return<uint32_t> getVendorId() override {
        return kVendorId;
    }

    Return<void> getPortInfo(getPortInfo_cb _hidl_cb) override {
        hidl_vec<HdmiPortInfo> ports(1);
        ports[0].type = HdmiPortType::OUTPUT;
        ports[0].portId = 1;
        ports[0].cecSupported = true;
        ports[0].arcSupported = false;
        ports[0].physicalAddress = readPhysicalAddress();
        _hidl_cb(ports);
        return Void();
    }

    Return<void> setOption(OptionKey key, bool value) override {
        if (key == OptionKey::ENABLE_CEC) {
            mEnabled = value;
            mCecOn = (writeSysfs(std::string(kCecBase) + "/enable", value ? "1" : "0") == 0) && value;
        } else if (key == OptionKey::SYSTEM_CEC_CONTROL) {
            mSystemControl = value;
        }
        return Void();
    }

    Return<void> setLanguage(const android::hardware::hidl_string&) override {
        return Void();
    }

    Return<void> enableAudioReturnChannel(int32_t, bool) override {
        return Void();
    }

    Return<bool> isConnected(int32_t portId) override {
        return (portId == 1) && (readSwitchConnected() || readFbHpdPowered());
    }

private:
    void rxLoop() {
        int rfd = open((std::string(kCecBase) + "/rd_msg").c_str(), O_RDONLY);
        if (rfd < 0) {
            ALOGE("Failed to open %s/rd_msg: %s", kCecBase, strerror(errno));
            return;
        }
        bool lastSwitch = readSwitchConnected();
        bool reportedConnected = lastSwitch || readFbHpdPowered();
        struct pollfd pfd = { .fd = rfd, .events = POLLPRI | POLLERR, .revents = 0 };
        while (mRunning) {
            int pr = poll(&pfd, 1, 1000);
            if (mEnabled && !mCecOn) {
                // The first enable can race sysfs ownership at boot; keep trying
                mCecOn = (writeSysfs(std::string(kCecBase) + "/enable", "1") == 0);
                if (mCecOn) ALOGI("CEC enabled");
            }
            // Poll silent switch/hdmi/state every 1 s; only read fb1/hpd (which logs
            // DEV_DBG in mdss_hdmi_tx) on a switch state transition.
            bool nowSwitch = readSwitchConnected();
            if (nowSwitch != lastSwitch) {
                lastSwitch = nowSwitch;
                bool nowConnected = nowSwitch ? true : readFbHpdPowered();
                if (nowConnected != reportedConnected) {
                    reportedConnected = nowConnected;
                    sp<IHdmiCecCallback> cb;
                    {
                        std::lock_guard<std::mutex> lock(mCbMutex);
                        cb = mCallback;
                    }
                    if (cb != nullptr) {
                        HotplugEvent ev{ .connected = nowConnected, .portId = 1 };
                        auto ret = cb->onHotplugEvent(ev);
                        if (!ret.isOk()) {
                            ALOGW("onHotplugEvent failed (%s); clearing dead callback",
                                  ret.description().c_str());
                            std::lock_guard<std::mutex> lock(mCbMutex);
                            if (mCallback == cb) mCallback = nullptr;
                        }
                    }
                }
            }
            if (pr <= 0) continue;
            for (;;) {
                uint8_t buf[4096];
                lseek(rfd, 0, SEEK_SET);
                ssize_t n = read(rfd, buf, sizeof(buf));
                if (n < static_cast<ssize_t>(sizeof(mdss_cec_msg))) break;
                if (!mEnabled || !mSystemControl) continue;

                for (size_t off = 0; off + sizeof(mdss_cec_msg) <= static_cast<size_t>(n);
                     off += sizeof(mdss_cec_msg)) {
                    mdss_cec_msg rx{};
                    memcpy(&rx, buf + off, sizeof(rx));

                    CecMessage msg{};
                    msg.initiator = static_cast<CecLogicalAddress>(rx.sender_id & 0x0F);
                    msg.destination = static_cast<CecLogicalAddress>(rx.recvr_id & 0x0F);
                    if (rx.frame_size >= 2) {
                        size_t opLen = std::min<size_t>(rx.frame_size - 2, 14);
                        msg.body.resize(1 + opLen);
                        msg.body[0] = rx.opcode;
                        if (opLen > 0) memcpy(&msg.body[1], rx.operand, opLen);
                    }

                    sp<IHdmiCecCallback> cb;
                    {
                        std::lock_guard<std::mutex> lock(mCbMutex);
                        cb = mCallback;
                    }
                    if (cb != nullptr) {
                        auto ret = cb->onCecMessage(msg);
                        if (!ret.isOk()) {
                            ALOGW("onCecMessage failed (%s); clearing dead callback",
                                  ret.description().c_str());
                            std::lock_guard<std::mutex> lock(mCbMutex);
                            if (mCallback == cb) mCallback = nullptr;
                        }
                    }
                }
            }
        }
        close(rfd);
    }

    std::atomic<bool> mRunning;
    std::atomic<bool> mEnabled;
    std::atomic<bool> mSystemControl;
    std::atomic<bool> mCecOn{false};
    std::mutex mCbMutex;
    sp<IHdmiCecCallback> mCallback;
    std::thread mRxThread;
};

} // namespace

int main() {
    configureRpcThreadpool(1, true);
    sp<IHdmiCec> service = new Sp8096HdmiCec();
    if (service->registerAsService() != android::OK) {
        ALOGE("Failed to register SP8096 HDMI-CEC HAL service");
        return 1;
    }
    ALOGI("SP8096 HDMI-CEC HAL (fb1/cec) registered");
    joinRpcThreadpool();
    return 0;
}
