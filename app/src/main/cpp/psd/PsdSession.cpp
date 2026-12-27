#include "psd/PsdSession.h"

#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstdint>

#include "Psd/PsdChannel.h"
#include "Psd/PsdChannelType.h"
#include "Psd/PsdLayer.h"
#include "Psd/PsdParseDocument.h"
#include "Psd/PsdParseLayerMaskSection.h"
#include "common/Log.h"
#include "psd/LayerPixels.h"
#include "render/UploadQueue.h"

namespace vt {

std::unique_ptr<PsdSession> PsdSession::open(const std::string& path, std::string& error) {
    std::unique_ptr<PsdSession> s(new PsdSession());
    s->file_ = std::make_unique<AndroidFile>(&s->allocator_, path);
    if (!s->file_->OpenRead(L"")) {
        error = "open failed: " + path;
        return nullptr;
    }
    s->doc_ = psd::CreateDocument(s->file_.get(), &s->allocator_);
    if (!s->doc_) {
        error = "not a PSD";
        return nullptr;
    }
    if (s->doc_->isLargeDocument) {
        error = "PSB not supported";
        return nullptr;
    }
    s->sec_ = psd::ParseLayerMaskSection(s->doc_, s->file_.get(), &s->allocator_);
    if (!s->sec_) {
        error = "ParseLayerMaskSection failed";
        return nullptr;
    }
    return s;
}

PsdSession::~PsdSession() {
    if (sec_) psd::DestroyLayerMaskSection(sec_, &allocator_);
    if (doc_) psd::DestroyDocument(doc_, &allocator_);
    if (file_) file_->Close();
}

bool PsdSession::decode(int layerId, float scale, int maxTex, DecodedLayer& out) {
    std::lock_guard<std::mutex> lock(mu_);
    if (layerId < 0 || static_cast<unsigned>(layerId) >= sec_->layerCount) return false;
    if (doc_->bitsPerChannel != 8) {
        LOGW("decode: only 8 bits per channel supported");
        return false;
    }
    psd::Layer& layer = sec_->layers[layerId];
    const int w = layer.right - layer.left;
    const int h = layer.bottom - layer.top;
    if (w <= 0 || h <= 0) return false;

    // Целевой размер: не больше желаемого масштаба и не больше maxTex.
    float s = std::min({scale, 1.f, static_cast<float>(maxTex) / static_cast<float>(w),
                        static_cast<float>(maxTex) / static_cast<float>(h)});
    const int tw = std::max(1, static_cast<int>(std::lround(w * s)));
    const int th = std::max(1, static_cast<int>(std::lround(h * s)));

    auto t0 = std::chrono::steady_clock::now();
    auto freeChannels = [this](psd::Layer* ptr) {
        auto& layer = *ptr;
        // Сразу освобождаем полноразмерные каналы (повторный ExtractLayer требует data == nullptr).
        for (unsigned i = 0; i < layer.channelCount; ++i) {
            if (layer.channels[i].data) {
                allocator_.Free(layer.channels[i].data);
                layer.channels[i].data = nullptr;
            }
        }
    };
    std::unique_ptr<psd::Layer, decltype(freeChannels)> cleanup(&layer, freeChannels);
    psd::ExtractLayer(doc_, file_.get(), &allocator_, &layer);  // пики памяти: ~4*w*h байт

    const uint8_t* ch[4] = {nullptr, nullptr, nullptr, nullptr};  // R, G, B, A
    for (unsigned i = 0; i < layer.channelCount; ++i) {
        const psd::Channel& c = layer.channels[i];
        if (!c.data) continue;
        if (c.type == psd::channelType::R) ch[0] = static_cast<const uint8_t*>(c.data);
        else if (c.type == psd::channelType::G) ch[1] = static_cast<const uint8_t*>(c.data);
        else if (c.type == psd::channelType::B) ch[2] = static_cast<const uint8_t*>(c.data);
        else if (c.type == psd::channelType::TRANSPARENCY_MASK) ch[3] = static_cast<const uint8_t*>(c.data);
    }

    bool ok = ch[0] && ch[1] && ch[2];
    if (ok) {
        out.layerId = layerId;
        out.width = tw;
        out.height = th;
        out.rgba = uploadQueue::acquireBuffer(static_cast<size_t>(tw) * th * 4);
        pixels::packLayer(ch, w, h, tw, th, out.rgba.data());
    } else {
        LOGW("layer %d: RGB channels missing", layerId);
    }

    cleanup.reset();
    auto ms = std::chrono::duration_cast<std::chrono::milliseconds>(
                  std::chrono::steady_clock::now() - t0).count();
    LOGI("decode layer %d: %dx%d -> %dx%d (%.1f MB) %lld ms", layerId, w, h, tw, th,
         4.0 * tw * th / 1048576.0, static_cast<long long>(ms));
    return ok;
}

}  // namespace vt
