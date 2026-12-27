// JNI для рендерера. Все вызовы (кроме create) приходят из GL-потока.
// Указатель на Renderer хранится в Kotlin как Long.
#include "render/MeshPackPolicy.h"
#include "render/PackPolicy.h"
#include <android/bitmap.h>
#include <jni.h>
#include <cstring>
#include <memory>
#include <type_traits>
#include <new>
#include <vector>

#include "render/Renderer.h"
#include "render/UploadBufferPolicy.h"
#include "render/UploadQueue.h"

namespace {
// Release even when a renderer allocation throws or the next JNI call fails.
template<class Array, class Get, class Release>
auto pin(JNIEnv* env, Array array, Get get, Release release) {
    auto* data = array ? (env->*get)(array, nullptr) : nullptr;
    auto unpin = [=](auto* ptr) { (env->*release)(array, ptr, JNI_ABORT); };
    return std::unique_ptr<std::remove_pointer_t<decltype(data)>, decltype(unpin)>(data, unpin);
}

auto pinInts(JNIEnv* env, jintArray a) {
    return pin(env, a, &JNIEnv::GetIntArrayElements, &JNIEnv::ReleaseIntArrayElements);
}

auto pinFloats(JNIEnv* env, jfloatArray a) {
    return pin(env, a, &JNIEnv::GetFloatArrayElements, &JNIEnv::ReleaseFloatArrayElements);
}

auto pinBytes(JNIEnv* env, jbyteArray a) {
    return pin(env, a, &JNIEnv::GetByteArrayElements, &JNIEnv::ReleaseByteArrayElements);
}

void reportOom(JNIEnv* env) {
    if (env->ExceptionCheck()) return;
    jclass error = env->FindClass("java/lang/OutOfMemoryError");
    if (error) env->ThrowNew(error, "Native renderer allocation failed");
}

vt::Renderer* R(jlong h) { return reinterpret_cast<vt::Renderer*>(h); }
}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_vibetoon_nativebridge_RenderNative_create(JNIEnv* env, jobject) try {
    return reinterpret_cast<jlong>(new vt::Renderer());
} catch (const std::bad_alloc&) { reportOom(env); return 0; }

JNIEXPORT void JNICALL
Java_com_vibetoon_nativebridge_RenderNative_destroy(JNIEnv* env, jobject, jlong h) try {
    if (!h) return;
    std::unique_ptr<vt::Renderer> renderer(R(h));
    renderer->release();  // вызывать с текущим GL-контекстом
} catch (const std::bad_alloc&) { reportOom(env); }

JNIEXPORT jint JNICALL
Java_com_vibetoon_nativebridge_RenderNative_initGL(JNIEnv*, jobject, jlong h) try {
    if (!h) return -1;
    return R(h)->initGL();
} catch (const std::bad_alloc&) { return -1; }

JNIEXPORT void JNICALL
Java_com_vibetoon_nativebridge_RenderNative_setViewport(JNIEnv* env, jobject, jlong h, jint w, jint hh) try {
    if (!h) return;
    R(h)->setViewport(w, hh);
} catch (const std::bad_alloc&) { reportOom(env); }

JNIEXPORT void JNICALL
Java_com_vibetoon_nativebridge_RenderNative_setCanvas(JNIEnv* env, jobject, jlong h, jint w, jint hh) try {
    if (!h) return;
    R(h)->setCanvas(w, hh);
} catch (const std::bad_alloc&) { reportOom(env); }

// ops: n*4 int (op, layerId, blend, flags); params: n*8 float (a, b, c, d, tx, ty, opacity, 0)
JNIEXPORT void JNICALL
Java_com_vibetoon_nativebridge_RenderNative_setScene(JNIEnv* env, jobject, jlong h,
                                                      jintArray ops, jfloatArray params) try {
    if (!h) return;
    if (!ops || !params) { R(h)->setScene(nullptr, nullptr, 0); return; }
    // спринт 65: несогласованные длины - применяется целый префикс операций (раньше выход: оставалась прежняя сцена)
    const int n = vt::pack::fixedPrefix(env->GetArrayLength(ops) / 4, env->GetArrayLength(params), 8);
    auto opsData = pinInts(env, ops);
    auto* o = opsData.get();
    if (!o) return;
    auto paramsData = pinFloats(env, params);
    auto* p = paramsData.get();
    if (!p) return;
    R(h)->setScene(o, p, n);
} catch (const std::bad_alloc&) { reportOom(env); }

// Warp: ids - слои, offsets - по 32 float (16 точек x 2) на слой
JNIEXPORT void JNICALL
Java_com_vibetoon_nativebridge_RenderNative_setWarps(JNIEnv* env, jobject, jlong h, jintArray ids, jfloatArray offsets) try {
    if (!h) return;
    if (!ids || !offsets) { R(h)->setWarps(nullptr, nullptr, 0); return; }
    // спринт 65: обрезанный массив - целые записи применяются, остальные сбрасываются (раньше оставались прежние: «залипание»)
    const int n = vt::pack::fixedPrefix(env->GetArrayLength(ids), env->GetArrayLength(offsets), 32);
    auto idsData = pinInts(env, ids);
    auto* i = idsData.get();
    if (!i) return;
    auto offsetsData = pinFloats(env, offsets);
    auto* o = offsetsData.get();
    if (!o) return;
    R(h)->setWarps(i, o, n);
} catch (const std::bad_alloc&) { reportOom(env); }

// Perspective: ids - слои, mats - по 9 float (3x3 по столбцам) на слой
JNIEXPORT void JNICALL
Java_com_vibetoon_nativebridge_RenderNative_setPerspectives(JNIEnv* env, jobject, jlong h, jintArray ids, jfloatArray mats) try {
    if (!h) return;
    if (!ids || !mats) { R(h)->setPerspectives(nullptr, nullptr, 0); return; }
    // спринт 65: обрезанный массив - целые записи применяются, остальные сбрасываются (раньше оставались прежние: «залипание»)
    const int n = vt::pack::fixedPrefix(env->GetArrayLength(ids), env->GetArrayLength(mats), 9);
    auto idsData = pinInts(env, ids);
    auto* i = idsData.get();
    if (!i) return;
    auto matsData = pinFloats(env, mats);
    auto* m = matsData.get();
    if (!m) return;
    R(h)->setPerspectives(i, m, n);
} catch (const std::bad_alloc&) { reportOom(env); }

// Эффекты слоёв: ids - слои, counts - число эффектов на слой, data - по 10 float на эффект
JNIEXPORT void JNICALL
Java_com_vibetoon_nativebridge_RenderNative_setEffects(JNIEnv* env, jobject, jlong h, jintArray ids, jintArray counts, jfloatArray data) try {
    if (!h) return;
    if (!ids || !counts || !data) { R(h)->setEffects(nullptr, nullptr, 0, nullptr); return; }
    const jsize declared = env->GetArrayLength(ids) < env->GetArrayLength(counts) ? env->GetArrayLength(ids) : env->GetArrayLength(counts);
    auto idsData = pinInts(env, ids);
    auto* i = idsData.get();
    if (!i) return;
    auto countsData = pinInts(env, counts);
    auto* c = countsData.get();
    if (!c) return;
    auto pinnedData = pinFloats(env, data);
    auto* d = pinnedData.get();
    if (!d) return;
    // спринт 65: отрицательный счётчик раньше уменьшал требуемую длину - чтение за концом массива. Теперь - префикс
    // слоёв, чьи эффекты целиком есть в данных; отрицательный счётчик = 0 эффектов
    const int n = vt::pack::effectPrefix(c, declared, env->GetArrayLength(data));
    R(h)->setEffects(i, c, n, d);
} catch (const std::bad_alloc&) { reportOom(env); }

// Turbulent Displace: ids - слои, data - по 4 float (intensity, size, complexity, seed) на слой
JNIEXPORT void JNICALL
Java_com_vibetoon_nativebridge_RenderNative_setTurbulence(JNIEnv* env, jobject, jlong h, jintArray ids, jfloatArray data) try {
    if (!h) return;
    if (!ids || !data) { R(h)->setTurbulence(nullptr, nullptr, 0); return; }
    // спринт 65: обрезанный массив - целые записи применяются, остальные сбрасываются (раньше оставались прежние: «залипание»)
    const int n = vt::pack::fixedPrefix(env->GetArrayLength(ids), env->GetArrayLength(data), 4);
    auto idsData = pinInts(env, ids);
    auto* i = idsData.get();
    if (!i) return;
    auto pinnedData = pinFloats(env, data);
    auto* d = pinnedData.get();
    if (!d) return;
    R(h)->setTurbulence(i, d, n);
} catch (const std::bad_alloc&) { reportOom(env); }

// Mesh: ids - слои; counts - [вершин, треугольников] на слой; verts - по 4 float на вершину; tris - индексы
JNIEXPORT void JNICALL
Java_com_vibetoon_nativebridge_RenderNative_setMeshes(JNIEnv* env, jobject, jlong h, jintArray ids, jintArray counts,
                                                      jfloatArray verts, jintArray tris) try {
    if (!h) return;
    if (!ids || !counts || !verts || !tris) { R(h)->setMeshes(nullptr, nullptr, 0, nullptr, nullptr); return; }
    // спринт 65: короткий counts - сетки без счётчиков сбрасываются (раньше выход и прежние сетки «залипали»)
    const jsize n = vt::pack::fixedPrefix(env->GetArrayLength(ids), env->GetArrayLength(counts), 2);
    auto idsData = pinInts(env, ids);
    auto* i = idsData.get();
    if (!i) return;
    auto countsData = pinInts(env, counts);
    auto* c = countsData.get();
    if (!c) return;
    auto vertsData = pinFloats(env, verts);
    auto* v = vertsData.get();
    if (!v) return;
    auto trisData = pinInts(env, tris);
    auto* t = trisData.get();
    if (!t) return;
    // спринт 43: сетки проверяются по одной - рассогласование в конце пакета не сбрасывает предыдущие сетки
    const int fit = vt::meshpack::fittingPrefix(c, n, env->GetArrayLength(verts), env->GetArrayLength(tris));
    R(h)->setMeshes(i, c, fit, v, t);
} catch (const std::bad_alloc&) { reportOom(env); }

JNIEXPORT void JNICALL
Java_com_vibetoon_nativebridge_RenderNative_setCamera(JNIEnv* env, jobject, jlong h, jfloat zoom,
                                                       jfloat panX, jfloat panY, jfloat rotDeg,
                                                       jboolean flipX, jboolean flipY) try {
    if (!h) return;
    R(h)->setCamera(zoom, panX, panY, rotDeg, flipX == JNI_TRUE, flipY == JNI_TRUE);
} catch (const std::bad_alloc&) { reportOom(env); }

JNIEXPORT void JNICALL
Java_com_vibetoon_nativebridge_RenderNative_setBackground(JNIEnv* env, jobject, jlong h, jint argb) try {
    if (!h) return;
    const unsigned c = static_cast<unsigned>(argb);
    R(h)->setBackground(((c >> 16) & 0xFF) / 255.f, ((c >> 8) & 0xFF) / 255.f, (c & 0xFF) / 255.f,
                        ((c >> 24) & 0xFF) / 255.f);
} catch (const std::bad_alloc&) { reportOom(env); }

// Передаёт Bitmap (RGBA_8888, premultiplied alpha, как выдаёт BitmapFactory) в очередь загрузки
// текстур: пиксели копируются построчно с учётом stride, дальше путь тот же, что у слоёв PSD.
// Возвращает false, если формат не RGBA_8888 или Bitmap нельзя заблокировать.
static jboolean uploadBitmap(JNIEnv* env, jint layerId, jobject bitmap, bool checked, uint64_t ticket, bool shadow = false) {
    AndroidBitmapInfo info;
    if (!bitmap || AndroidBitmap_getInfo(env, bitmap, &info) != ANDROID_BITMAP_RESULT_SUCCESS) return JNI_FALSE;
    if (info.format != ANDROID_BITMAP_FORMAT_RGBA_8888 || info.width == 0 || info.height == 0) return JNI_FALSE;
    void* pixels = nullptr;
    if (AndroidBitmap_lockPixels(env, bitmap, &pixels) != ANDROID_BITMAP_RESULT_SUCCESS || !pixels) return JNI_FALSE;

    vt::PendingUpload up;
    up.layerId = layerId;
    up.width = static_cast<int>(info.width);
    up.height = static_cast<int>(info.height);
    const size_t total = static_cast<size_t>(info.width) * info.height * 4;
    // Спринт 31: буфер из пула (без нового выделения на каждый кадр видео/рисунка); без stride-выравнивания - один memcpy.
    try { up.rgba = vt::uploadQueue::acquireBuffer(total); }
    catch (const std::bad_alloc&) { AndroidBitmap_unlockPixels(env, bitmap); return JNI_FALSE; }
    const auto* src = static_cast<const uint8_t*>(pixels);
    if (vt::uploadbuf::singleCopy(info.stride, info.width)) {
        std::memcpy(up.rgba.data(), src, total);
    } else {
        for (uint32_t y = 0; y < info.height; ++y) {
            std::memcpy(&up.rgba[static_cast<size_t>(y) * info.width * 4], src + static_cast<size_t>(y) * info.stride,
                        static_cast<size_t>(info.width) * 4);
        }
    }
    AndroidBitmap_unlockPixels(env, bitmap);
    // 0.4.0: альфа-канал для hit-test считается здесь (поток загрузчика), а не проходом по всем пикселям на GL-потоке;
    // не хватило памяти - GL-поток посчитает его сам, как раньше
    if (!shadow) {
        try {
            const size_t px = static_cast<size_t>(info.width) * info.height;
            up.alpha.resize(px);
            const uint8_t* rgba = up.rgba.data();
            uint8_t* a = up.alpha.data();
            for (size_t i = 0; i < px; ++i) a[i] = rgba[i * 4 + 3];
        } catch (const std::bad_alloc&) { up.alpha = std::vector<uint8_t>(); }
    }
    if (shadow) { vt::uploadQueue::pushShadow(std::move(up)); return JNI_TRUE; }
    if (checked) {
        // pushIfCurrent при отказе буфер не забирает: устаревший кадр возвращает память в пул
        if (vt::uploadQueue::pushIfCurrent(std::move(up), ticket)) return JNI_TRUE;
        vt::uploadQueue::recycleBuffer(std::move(up.rgba));
        return JNI_FALSE;
    }
    vt::uploadQueue::push(std::move(up));
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL
Java_com_vibetoon_nativebridge_RenderNative_uploadBitmap(JNIEnv* env, jobject, jint layerId, jobject bitmap) try {
    return uploadBitmap(env, layerId, bitmap, false, 0);
} catch (const std::bad_alloc&) { return JNI_FALSE; }
// Спринт 65: в очереди ещё есть загрузка для слоя (рисунок кадра не лёг в текстуру) - Kotlin ждёт её перед записью.
JNIEXPORT jboolean JNICALL
Java_com_vibetoon_nativebridge_RenderNative_uploadPendingFor(JNIEnv*, jobject, jint layerId) {
    return vt::uploadQueue::pendingFor(layerId) ? JNI_TRUE : JNI_FALSE;
}
JNIEXPORT jlong JNICALL
Java_com_vibetoon_nativebridge_RenderNative_textureUploadTicket(JNIEnv*, jobject, jint layerId) {
    return static_cast<jlong>(vt::uploadQueue::ticket(layerId));
}
JNIEXPORT jboolean JNICALL
Java_com_vibetoon_nativebridge_RenderNative_uploadBitmapIfCurrent(JNIEnv* env, jobject, jint layerId, jobject bitmap, jlong ticket) try {
    return uploadBitmap(env, layerId, bitmap, true, static_cast<uint64_t>(ticket));
} catch (const std::bad_alloc&) { return JNI_FALSE; }

// Теневая текстура участника символа: используется только ближайшим снимком символа (kCaptureShadow),
// текстура слоя в редакторе не меняется.
JNIEXPORT jboolean JNICALL
Java_com_vibetoon_nativebridge_RenderNative_uploadShadowBitmap(JNIEnv* env, jobject, jint layerId, jobject bitmap) try {
    return uploadBitmap(env, layerId, bitmap, false, 0, true);
} catch (const std::bad_alloc&) { return JNI_FALSE; }

// Сколько байт ждёт загрузки в GPU (ограничение памяти при массовом восстановлении текстур).
JNIEXPORT jlong JNICALL
Java_com_vibetoon_nativebridge_RenderNative_pendingUploadBytes(JNIEnv*, jobject) {
    return static_cast<jlong>(vt::uploadQueue::bytes());
}

JNIEXPORT void JNICALL
Java_com_vibetoon_nativebridge_RenderNative_setInteractive(JNIEnv* env, jobject, jlong h, jboolean on) try {
    if (!h) return;
    R(h)->setInteractive(on == JNI_TRUE);
} catch (const std::bad_alloc&) { reportOom(env); }

// 0.4.0: идёт Play - рисунки кадра загружаются в текстуры за один кадр GL (UploadBudgetPolicy).
JNIEXPORT void JNICALL
Java_com_vibetoon_nativebridge_RenderNative_setPlayback(JNIEnv* env, jobject, jlong h, jboolean on) try {
    if (!h) return;
    R(h)->setPlayback(on == JNI_TRUE);
} catch (const std::bad_alloc&) { reportOom(env); }

// 0.5.0: «Разрешение при Play» - доля стороны буфера сцены во время Play (PlaybackScalePolicy.h).
JNIEXPORT void JNICALL
Java_com_vibetoon_nativebridge_RenderNative_setPlaybackScale(JNIEnv* env, jobject, jlong h, jfloat scale) try {
    if (!h) return;
    R(h)->setPlaybackScale(static_cast<float>(scale));
} catch (const std::bad_alloc&) { reportOom(env); }

// 0.8.37: протяжка таймлайна - уменьшенный буфер без бюджета загрузки Play (PlaybackScalePolicy.h: wanted).
JNIEXPORT void JNICALL
Java_com_vibetoon_nativebridge_RenderNative_setScrubPreview(JNIEnv* env, jobject, jlong h, jboolean on) try {
    if (!h) return;
    R(h)->setScrubPreview(on == JNI_TRUE);
} catch (const std::bad_alloc&) { reportOom(env); }

// 0.8.39: бюджет эффектов превью (FxBudget.kt): 0 - полный, 1 - облегчённый, 2 - тяжёлые эффекты выключены на время Play.
JNIEXPORT void JNICALL
Java_com_vibetoon_nativebridge_RenderNative_setFxPreviewLevel(JNIEnv* env, jobject, jlong h, jint level) try {
    if (!h) return;
    R(h)->setFxPreviewLevel(static_cast<int>(level));
} catch (const std::bad_alloc&) { reportOom(env); }

// Формы символов для экземпляров: применяется вместе со сценой (тот же кадр GL).
JNIEXPORT void JNICALL
Java_com_vibetoon_nativebridge_RenderNative_setTextureAliases(JNIEnv* env, jobject, jlong h, jintArray ids, jintArray prim, jintArray fb, jfloatArray rects) try {
    if (!h) return;
    if (!ids || !prim || !fb || !rects) { R(h)->setTextureAliases(nullptr, nullptr, nullptr, nullptr, 0); return; }
    const jsize n = env->GetArrayLength(ids);
    if (env->GetArrayLength(prim) < n || env->GetArrayLength(fb) < n || env->GetArrayLength(rects) / 8 < n) return;
    std::vector<jint> a(n), b(n), c(n);
    std::vector<jfloat> r(static_cast<size_t>(n) * 8);
    if (n > 0) {
        env->GetIntArrayRegion(ids, 0, n, a.data());
        env->GetIntArrayRegion(prim, 0, n, b.data());
        env->GetIntArrayRegion(fb, 0, n, c.data());
        env->GetFloatArrayRegion(rects, 0, n * 8, r.data());
    }
    R(h)->setTextureAliases(reinterpret_cast<const int*>(a.data()), reinterpret_cast<const int*>(b.data()),
                            reinterpret_cast<const int*>(c.data()), r.data(), static_cast<int>(n));
} catch (const std::bad_alloc&) { reportOom(env); }

// Спринт 45: обрезка слоёв (вкладка «Обрезка»): id и по 4 числа l, t, r, b в долях текстуры.
JNIEXPORT void JNICALL
Java_com_vibetoon_nativebridge_RenderNative_setCrops(JNIEnv* env, jobject, jlong h, jintArray ids, jfloatArray rects) try {
    if (!h) return;
    if (!ids || !rects) { R(h)->setCrops(nullptr, nullptr, 0); return; }
    const jsize n = env->GetArrayLength(ids);
    if (env->GetArrayLength(rects) / 4 < n) return;
    std::vector<jint> a(n);
    std::vector<jfloat> r(static_cast<size_t>(n) * 4);
    if (n > 0) {
        env->GetIntArrayRegion(ids, 0, n, a.data());
        env->GetFloatArrayRegion(rects, 0, n * 4, r.data());
    }
    R(h)->setCrops(reinterpret_cast<const int*>(a.data()), r.data(), static_cast<int>(n));
} catch (const std::bad_alloc&) { reportOom(env); }

JNIEXPORT void JNICALL
Java_com_vibetoon_nativebridge_RenderNative_dropTextures(JNIEnv* env, jobject, jlong h, jintArray ids) try {
    if (!h) return;
    if (!ids) return;
    const jsize n = env->GetArrayLength(ids);
    std::vector<jint> a(n);
    if (n > 0) env->GetIntArrayRegion(ids, 0, n, a.data());
    R(h)->dropTextures(reinterpret_cast<const int*>(a.data()), static_cast<int>(n));
} catch (const std::bad_alloc&) { reportOom(env); }

// Пакет 29: бюджет GPU-памяти под текстуры (байты), считается в Kotlin по памяти устройства.
JNIEXPORT void JNICALL
Java_com_vibetoon_nativebridge_RenderNative_setTextureBudget(JNIEnv* env, jobject, jlong h, jlong bytes) try {
    if (!h) return;
    R(h)->setTextureBudget(static_cast<int64_t>(bytes));
} catch (const std::bad_alloc&) { reportOom(env); }

// [занято, бюджет] в байтах.
JNIEXPORT jlongArray JNICALL
Java_com_vibetoon_nativebridge_RenderNative_textureMemory(JNIEnv* env, jobject, jlong h) try {
    if (!h) return nullptr;
    const jlong v[2] = {static_cast<jlong>(R(h)->textureBytesUsed()), static_cast<jlong>(R(h)->textureBudget())};
    jlongArray out = env->NewLongArray(2);
    if (out) env->SetLongArrayRegion(out, 0, 2, v);
    return out;
} catch (const std::bad_alloc&) { reportOom(env); return nullptr; }

// Текстуры, которые можно вытеснить при нехватке памяти (Kotlin их восстановит). null - ни одной.
JNIEXPORT void JNICALL
Java_com_vibetoon_nativebridge_RenderNative_setEvictable(JNIEnv* env, jobject, jlong h, jintArray ids) try {
    if (!h) return;
    const jsize n = ids ? env->GetArrayLength(ids) : 0;
    std::vector<jint> a(n);
    if (n > 0) env->GetIntArrayRegion(ids, 0, n, a.data());
    R(h)->setEvictable(reinterpret_cast<const int*>(a.data()), static_cast<int>(n));
} catch (const std::bad_alloc&) { reportOom(env); }

// 0.7.7: освободить текстуры скрытых слоёв и далёких от кадра плашек (закреплённые пропускаются); число освобождённых.
JNIEXPORT jint JNICALL
Java_com_vibetoon_nativebridge_RenderNative_releaseTextures(JNIEnv* env, jobject, jlong h, jintArray ids) try {
    if (!h) return 0;
    if (!ids) return 0;
    const jsize n = env->GetArrayLength(ids);
    std::vector<jint> a(n);
    if (n > 0) env->GetIntArrayRegion(ids, 0, n, a.data());
    return R(h)->releaseTextures(reinterpret_cast<const int*>(a.data()), static_cast<int>(n));
} catch (const std::bad_alloc&) { return 0; }

// События памяти текстур [вид, id, ...] с прошлого вызова или null (их нет - без выделения памяти).
JNIEXPORT jintArray JNICALL
Java_com_vibetoon_nativebridge_RenderNative_takeTextureEvents(JNIEnv* env, jobject, jlong h) try {
    if (!h) return nullptr;
    std::vector<int> ev;
    R(h)->takeTextureEvents(ev);
    if (ev.empty()) return nullptr;
    jintArray out = env->NewIntArray(static_cast<jsize>(ev.size()));
    if (out) env->SetIntArrayRegion(out, 0, static_cast<jsize>(ev.size()), reinterpret_cast<const jint*>(ev.data()));
    return out;
} catch (const std::bad_alloc&) { return nullptr; }

// Отбрасывает ещё не загруженные в GPU текстуры предыдущего проекта
JNIEXPORT void JNICALL
Java_com_vibetoon_nativebridge_RenderNative_clearPendingUploads(JNIEnv*, jobject) {
    vt::uploadQueue::clear();
}

// Смена проекта: старые GPU-текстуры слоёв удаляются (иначе миниатюра нового слоя берёт картинку из прошлого проекта)
JNIEXPORT void JNICALL
Java_com_vibetoon_nativebridge_RenderNative_clearTextures(JNIEnv* env, jobject, jlong h) try {
    if (!h) return;
    R(h)->clearTextures();
} catch (const std::bad_alloc&) { reportOom(env); }

// quad: 8 float (4 угла рамки выделения в координатах холста) или null
JNIEXPORT void JNICALL
Java_com_vibetoon_nativebridge_RenderNative_setSelection(JNIEnv* env, jobject, jlong h, jfloatArray quad) try {
    if (!h) return;
    const int n = quad ? env->GetArrayLength(quad) / 8 : 0;
    if (n <= 0) {
        R(h)->setSelection(nullptr, 0);
        return;
    }
    auto quadData = pinFloats(env, quad);
    auto* q = quadData.get();
    if (!q) return;
    R(h)->setSelection(q, n);
} catch (const std::bad_alloc&) { reportOom(env); }

JNIEXPORT jint JNICALL
Java_com_vibetoon_nativebridge_RenderNative_hitTest(JNIEnv*, jobject, jlong h, jfloat x, jfloat y) try {
    if (!h) return -1;
    return R(h)->hitTest(x, y);
} catch (const std::bad_alloc&) { return -1; }

// Альфа слоя: первые 8 байт - ширина и высота (int32, little-endian), дальше по байту на пиксель; null - нет текстуры
JNIEXPORT jbyteArray JNICALL
Java_com_vibetoon_nativebridge_RenderNative_layerAlpha(JNIEnv* env, jobject, jlong h, jint layerId) try {
    if (!h) return nullptr;
    int w = 0, hh = 0;
    const uint8_t* a = R(h)->layerAlpha(layerId, w, hh);
    if (!a || w <= 0 || hh <= 0 || static_cast<int64_t>(w) * hh > INT32_MAX - 8) return nullptr;
    const jsize n = static_cast<jsize>(w) * hh;
    jbyteArray out = env->NewByteArray(8 + n);
    if (!out) return nullptr;
    jbyte head[8];
    for (int i = 0; i < 4; ++i) { head[i] = static_cast<jbyte>((w >> (8 * i)) & 0xFF); head[4 + i] = static_cast<jbyte>((hh >> (8 * i)) & 0xFF); }
    env->SetByteArrayRegion(out, 0, 8, head);
    env->SetByteArrayRegion(out, 8, n, reinterpret_cast<const jbyte*>(a));
    return out;
} catch (const std::bad_alloc&) { return nullptr; }

// Миниатюра слоя: size*size*4 байта RGBA premultiplied (строка 0 - верх); null - слой не загружен
JNIEXPORT jbyteArray JNICALL
Java_com_vibetoon_nativebridge_RenderNative_layerThumb(JNIEnv* env, jobject, jlong h, jint layerId, jint size) try {
    if (!h) return nullptr;
    std::vector<uint8_t> px;
    if (!R(h)->layerThumb(layerId, size, px)) return nullptr;
    jbyteArray out = env->NewByteArray(static_cast<jsize>(px.size()));
    if (!out) return nullptr;
    env->SetByteArrayRegion(out, 0, static_cast<jsize>(px.size()), reinterpret_cast<const jbyte*>(px.data()));
    return out;
} catch (const std::bad_alloc&) { return nullptr; }

// Пиксели слоя: первые 8 байт - ширина и высота (int32 LE), дальше RGBA premultiplied; null - нет текстуры
JNIEXPORT jbyteArray JNICALL
Java_com_vibetoon_nativebridge_RenderNative_layerPixels(JNIEnv* env, jobject, jlong h, jint layerId) try {
    if (!h) return nullptr;
    std::vector<uint8_t> px;
    int w = 0, hh = 0;
    if (!R(h)->readLayerPixels(layerId, px, w, hh)) return nullptr;
    jbyteArray out = env->NewByteArray(static_cast<jsize>(8 + px.size()));
    if (!out) return nullptr;
    jbyte head[8];
    for (int i = 0; i < 4; ++i) { head[i] = static_cast<jbyte>((w >> (8 * i)) & 0xFF); head[4 + i] = static_cast<jbyte>((hh >> (8 * i)) & 0xFF); }
    env->SetByteArrayRegion(out, 0, 8, head);
    env->SetByteArrayRegion(out, 8, static_cast<jsize>(px.size()), reinterpret_cast<const jbyte*>(px.data()));
    return out;
} catch (const std::bad_alloc&) { return nullptr; }

// Размер текстуры слоя в пикселях: [w, h] или null, если текстура ещё не загружена. Только из GL-потока.
JNIEXPORT jintArray JNICALL
Java_com_vibetoon_nativebridge_RenderNative_layerSize(JNIEnv* env, jobject, jlong h, jint layerId) try {
    if (!h) return nullptr;
    int w = 0, hh = 0;
    R(h)->layerAlpha(layerId, w, hh);
    if (w <= 0 || hh <= 0) return nullptr;
    jintArray out = env->NewIntArray(2);
    if (!out) return nullptr;
    const jint v[2] = {w, hh};
    env->SetIntArrayRegion(out, 0, 2, v);
    return out;
} catch (const std::bad_alloc&) { return nullptr; }

// Рисование (только из GL-потока): начало штриха; mode 0 - CAP_OPACITY, 1 - ACCUMULATE, 2 - ластик; shape 0 - круг, 1 - квадрат
JNIEXPORT jboolean JNICALL
Java_com_vibetoon_nativebridge_RenderNative_paintBegin(JNIEnv* env, jobject, jlong h, jint layerId, jint mode, jfloat opacity, jboolean alphaLock,
                                                      jfloat r, jfloat g, jfloat b, jint shape, jfloat hardness,
                                                      jint grainKind, jint grainMode, jfloat grainScale, jfloat grainContrast, jfloat roundness, jint curve, jbyteArray grain) try {
    if (!h) return JNI_FALSE;
    vt::Renderer::BrushPreset p;
    p.shape = shape; p.hardness = hardness; p.grainKind = grainKind; p.grainMode = grainMode;
    p.grainScale = grainScale; p.grainContrast = grainContrast; p.roundness = roundness; p.curve = curve;
    const bool hasGrain = grain && env->GetArrayLength(grain) >= vt::Renderer::kGrainSize * vt::Renderer::kGrainSize;
    auto grainData = pinBytes(env, hasGrain ? grain : nullptr);
    auto* gb = grainData.get();
    if (hasGrain && !gb) return JNI_FALSE;
    R(h)->applyStagedExt(p);   // 0.3.0: кончик/узор/режим своей кисти (stageBrushExt в том же событии GL-потока)
    const bool ok = R(h)->paintBegin(layerId, mode, opacity, alphaLock == JNI_TRUE, r, g, b, p, reinterpret_cast<const uint8_t*>(gb));
    return ok ? JNI_TRUE : JNI_FALSE;
} catch (const std::bad_alloc&) { return JNI_FALSE; }

// 0.6.0: причина последнего отказа paintBegin / paintGradient (render/PaintRefusal.h; 0 - отказа не было)
JNIEXPORT jint JNICALL
Java_com_vibetoon_nativebridge_RenderNative_paintRefusal(JNIEnv*, jobject, jlong h) try {
    return h ? R(h)->paintRefusal() : 0;
} catch (const std::bad_alloc&) { return 0; }

// Превью кисти w x h (RGBA premultiplied, строка 0 - верх); null - не удалось
JNIEXPORT jbyteArray JNICALL
Java_com_vibetoon_nativebridge_RenderNative_brushPreview(JNIEnv* env, jobject, jlong h, jint mode, jfloat r, jfloat g, jfloat b,
                                                        jint shape, jfloat hardness, jint grainKind, jint grainMode, jfloat grainScale,
                                                        jfloat grainContrast, jfloat roundness, jint curve, jbyteArray grain, jfloatArray dabs, jint count, jint w, jint hh) try {
    if (!h) return nullptr;
    if (!dabs || count <= 0 || env->GetArrayLength(dabs) / vt::Renderer::kDabStride < count) return nullptr;
    vt::Renderer::BrushPreset p;
    p.shape = shape; p.hardness = hardness; p.grainKind = grainKind; p.grainMode = grainMode;
    p.grainScale = grainScale; p.grainContrast = grainContrast; p.roundness = roundness; p.curve = curve;
    const bool hasGrain = grain && env->GetArrayLength(grain) >= vt::Renderer::kGrainSize * vt::Renderer::kGrainSize;
    auto grainData = pinBytes(env, hasGrain ? grain : nullptr);
    auto* gb = grainData.get();
    if (hasGrain && !gb) return nullptr;
    R(h)->applyStagedExt(p);
    auto dabsData = pinFloats(env, dabs);
    auto* d = dabsData.get();
    if (!d) return nullptr;
    std::vector<uint8_t> px;
    const bool ok = R(h)->brushPreview(mode, r, g, b, p, reinterpret_cast<const uint8_t*>(gb), d, count, w, hh, px);
    if (!ok) return nullptr;
    jbyteArray out = env->NewByteArray(static_cast<jsize>(px.size()));
    if (!out) return nullptr;
    env->SetByteArrayRegion(out, 0, static_cast<jsize>(px.size()), reinterpret_cast<const jbyte*>(px.data()));
    return out;
} catch (const std::bad_alloc&) { return nullptr; }

// 0.3.2: песочница конструктора кистей: мазки (starts - первый штамп каждого мазка) запекаются по одному с
// непрозрачностью штриха и режимом смешивания; RGBA premultiplied w x h или null.
JNIEXPORT jbyteArray JNICALL
Java_com_vibetoon_nativebridge_RenderNative_brushSandbox(JNIEnv* env, jobject, jlong h, jint mode, jfloat r, jfloat g, jfloat b,
                                                        jint shape, jfloat hardness, jint grainKind, jint grainMode, jfloat grainScale,
                                                        jfloat grainContrast, jfloat roundness, jint curve, jbyteArray grain, jfloatArray dabs, jint count,
                                                        jintArray starts, jfloat opacity, jint w, jint hh) try {
    if (!h) return nullptr;
    if (!dabs || count <= 0 || env->GetArrayLength(dabs) / vt::Renderer::kDabStride < count) return nullptr;
    if (w <= 0 || hh <= 0 || static_cast<long long>(w) * hh > 4096LL * 4096LL) return nullptr;
    vt::Renderer::BrushPreset p;
    p.shape = shape; p.hardness = hardness; p.grainKind = grainKind; p.grainMode = grainMode;
    p.grainScale = grainScale; p.grainContrast = grainContrast; p.roundness = roundness; p.curve = curve;
    R(h)->applyStagedExt(p);
    std::vector<int> st;
    if (starts) {
        const jsize n = env->GetArrayLength(starts);
        if (n > 0 && n <= 65536) { st.resize(static_cast<size_t>(n)); env->GetIntArrayRegion(starts, 0, n, reinterpret_cast<jint*>(st.data())); }
    }
    const bool hasGrain = grain && env->GetArrayLength(grain) >= vt::Renderer::kGrainSize * vt::Renderer::kGrainSize;
    auto grainData = pinBytes(env, hasGrain ? grain : nullptr);
    auto* gb = grainData.get();
    if (hasGrain && !gb) return nullptr;
    auto dabsData = pinFloats(env, dabs);
    auto* d = dabsData.get();
    if (!d) return nullptr;
    std::vector<uint8_t> px;
    const bool ok = R(h)->brushSandbox(mode, r, g, b, p, reinterpret_cast<const uint8_t*>(gb), d, count,
                                       st.empty() ? nullptr : st.data(), static_cast<int>(st.size()), opacity, w, hh, px);
    if (!ok) return nullptr;
    jbyteArray out = env->NewByteArray(static_cast<jsize>(px.size()));
    if (!out) return nullptr;
    env->SetByteArrayRegion(out, 0, static_cast<jsize>(px.size()), reinterpret_cast<const jbyte*>(px.data()));
    return out;
} catch (const std::bad_alloc&) { return nullptr; }

// 0.3.3: живой мазок песочницы: только новые штампы; результат - [x, y, w, h] в rect и пиксели прямоугольника
// (RGBA premultiplied, строка 0 - верх) или null (нечего показывать / ошибка; rect тогда нулевой).
JNIEXPORT jbyteArray JNICALL
Java_com_vibetoon_nativebridge_RenderNative_brushSandboxLive(JNIEnv* env, jobject, jlong h, jint mode, jfloat r, jfloat g, jfloat b,
                                                            jint shape, jfloat hardness, jint grainKind, jint grainMode, jfloat grainScale,
                                                            jfloat grainContrast, jfloat roundness, jint curve, jbyteArray grain, jfloatArray dabs, jint count,
                                                            jint flags, jfloat opacity, jint w, jint hh, jintArray rectOut) try {
    if (!h) return nullptr;
    if (w <= 0 || hh <= 0 || static_cast<long long>(w) * hh > 4096LL * 4096LL) return nullptr;
    if (count < 0 || (count > 0 && (!dabs || env->GetArrayLength(dabs) / vt::Renderer::kDabStride < count))) return nullptr;
    vt::Renderer::BrushPreset p;
    p.shape = shape; p.hardness = hardness; p.grainKind = grainKind; p.grainMode = grainMode;
    p.grainScale = grainScale; p.grainContrast = grainContrast; p.roundness = roundness; p.curve = curve;
    R(h)->applyStagedExt(p);
    const bool hasGrain = grain && env->GetArrayLength(grain) >= vt::Renderer::kGrainSize * vt::Renderer::kGrainSize;
    auto grainData = pinBytes(env, hasGrain ? grain : nullptr);
    auto* gb = grainData.get();
    if (hasGrain && !gb) return nullptr;
    auto dabsData = pinFloats(env, count > 0 ? dabs : nullptr);
    auto* d = dabsData.get();
    if (count > 0 && !d) return nullptr;
    std::vector<uint8_t> px;
    int rect[4] = {0, 0, 0, 0};
    const bool ok = R(h)->brushSandboxLive(mode, r, g, b, p, reinterpret_cast<const uint8_t*>(gb), d, count, flags, opacity, w, hh, rect, px);
    if (rectOut && env->GetArrayLength(rectOut) >= 4) {
        const jint rr[4] = {rect[0], rect[1], rect[2], rect[3]};
        env->SetIntArrayRegion(rectOut, 0, 4, rr);
    }
    if (!ok || px.empty()) return nullptr;
    jbyteArray out = env->NewByteArray(static_cast<jsize>(px.size()));
    if (!out) return nullptr;
    env->SetByteArrayRegion(out, 0, static_cast<jsize>(px.size()), reinterpret_cast<const jbyte*>(px.data()));
    return out;
} catch (const std::bad_alloc&) { return nullptr; }

// 0.3.0: расширенные параметры своей кисти для следующего paintBegin/brushPreview. ext - kCount float или null (как в 0.2);
// tip/pattern - маски w x h (по байту на пиксель) или null, ключ - 64 бита хэша содержимого (кэш текстур в GPU).
JNIEXPORT void JNICALL
Java_com_vibetoon_nativebridge_RenderNative_stageBrushExt(JNIEnv* env, jobject, jlong h, jfloatArray ext, jlong tipKey, jbyteArray tip, jint tw, jint th,
                                                         jlong patKey, jbyteArray pat, jint pw, jint ph) try {
    if (!h) return;
    float v[vt::brushext::kCount] = {};
    int n = 0;
    if (ext && env->GetArrayLength(ext) >= vt::brushext::kCount) { env->GetFloatArrayRegion(ext, 0, vt::brushext::kCount, v); n = vt::brushext::kCount; }
    std::vector<uint8_t> tb, pb;
    if (tip && vt::brushext::validTexture(tw, th, env->GetArrayLength(tip))) {
        tb.resize(static_cast<size_t>(tw) * th);
        env->GetByteArrayRegion(tip, 0, static_cast<jsize>(tb.size()), reinterpret_cast<jbyte*>(tb.data()));
    }
    if (pat && vt::brushext::validTexture(pw, ph, env->GetArrayLength(pat))) {
        pb.resize(static_cast<size_t>(pw) * ph);
        env->GetByteArrayRegion(pat, 0, static_cast<jsize>(pb.size()), reinterpret_cast<jbyte*>(pb.data()));
    }
    R(h)->stageBrushExt(n ? v : nullptr, n, static_cast<uint64_t>(tipKey), tb.empty() ? nullptr : tb.data(), tw, th,
                        static_cast<uint64_t>(patKey), pb.empty() ? nullptr : pb.data(), pw, ph);
} catch (const std::bad_alloc&) { reportOom(env); }

// 0.4.4: маска выделения для следующих штрихов слоя layerId (key 0 - снять). Покрытие cov (w*h байт) читается из
// Java, только если такой маски на GPU ещё нет: повторные штрихи в том же выделении не копируют мегабайты.
JNIEXPORT jboolean JNICALL
Java_com_vibetoon_nativebridge_RenderNative_paintClip(JNIEnv* env, jobject, jlong h, jint layerId, jlong key, jint w, jint hh,
                                                     jintArray bounds, jbyteArray cov) try {
    if (!h) return JNI_FALSE;
    const uint64_t k = static_cast<uint64_t>(key);
    if (k == 0 || !bounds || env->GetArrayLength(bounds) < 4) return R(h)->paintSetClip(layerId, 0, 0, 0, nullptr, nullptr) ? JNI_TRUE : JNI_FALSE;
    jint b[4]; env->GetIntArrayRegion(bounds, 0, 4, b);
    const int bi[4] = {b[0], b[1], b[2], b[3]};
    if (!R(h)->paintClipNeedsData(k)) return R(h)->paintSetClip(layerId, k, w, hh, bi, nullptr) ? JNI_TRUE : JNI_FALSE;
    size_t n = 0;
    if (!cov || !vt::paintclip::maskBytes(w, hh, n) || static_cast<size_t>(env->GetArrayLength(cov)) < n) {
        R(h)->paintSetClip(layerId, 0, 0, 0, nullptr, nullptr);
        return JNI_FALSE;
    }
    auto covData = pinBytes(env, cov);
    auto* c = covData.get();
    if (!c) return JNI_FALSE;
    const bool ok = R(h)->paintSetClip(layerId, k, w, hh, bi, reinterpret_cast<const uint8_t*>(c));
    return ok ? JNI_TRUE : JNI_FALSE;
} catch (const std::bad_alloc&) { return JNI_FALSE; }

// count штампов по kDabStride float (DabStroker.STRIDE): x, y, радиус, непрозрачность, поворот, размытие, сдвиги HSV
JNIEXPORT void JNICALL
Java_com_vibetoon_nativebridge_RenderNative_paintDabs(JNIEnv* env, jobject, jlong h, jfloatArray dabs, jint count) try {
    if (!h) return;
    if (!dabs || count <= 0 || env->GetArrayLength(dabs) / vt::Renderer::kDabStride < count) return;
    auto dabsData = pinFloats(env, dabs);
    auto* d = dabsData.get();
    if (!d) return;
    R(h)->paintDabs(d, count);
} catch (const std::bad_alloc&) { reportOom(env); }

JNIEXPORT jboolean JNICALL
Java_com_vibetoon_nativebridge_RenderNative_paintGradient(JNIEnv* env, jobject, jlong h, jint layerId, jfloatArray geometry) try {
    if (!h) return JNI_FALSE;
    // 0.4.5: 10 чисел - линейный градиент (как раньше), 11-е - признак радиального
    const jsize n = geometry ? env->GetArrayLength(geometry) : 0;
    if (n != 10 && n != 11) return JNI_FALSE;
    float g[11] = {0.f}; env->GetFloatArrayRegion(geometry, 0, n, g);
    return R(h)->paintGradient(layerId, g) ? JNI_TRUE : JNI_FALSE;
} catch (const std::bad_alloc&) { return JNI_FALSE; }

// Асинхронный конец штриха (чтение в PBO): true - чтение поставлено в очередь
JNIEXPORT jboolean JNICALL
Java_com_vibetoon_nativebridge_RenderNative_paintEndAsync(JNIEnv*, jobject, jlong h, jint layerId) try {
    if (!h) return JNI_FALSE;
    return R(h)->paintEndAsync(layerId) ? JNI_TRUE : JNI_FALSE;
} catch (const std::bad_alloc&) { return JNI_FALSE; }

// Результат асинхронного чтения: null - очередь пуста/ошибка, пустой массив - ещё читается, иначе как paintEnd
JNIEXPORT jbyteArray JNICALL
Java_com_vibetoon_nativebridge_RenderNative_paintPoll(JNIEnv* env, jobject, jlong h) try {
    if (!h) return nullptr;
    std::vector<uint8_t> out;
    const int st = R(h)->paintPoll(out);
    if (st < 0) return nullptr;
    const jsize n = st == 0 ? 0 : static_cast<jsize>(out.size());
    jbyteArray arr = env->NewByteArray(n);
    if (!arr) return nullptr;
    if (n > 0) env->SetByteArrayRegion(arr, 0, n, reinterpret_cast<const jbyte*>(out.data()));
    return arr;
} catch (const std::bad_alloc&) { return nullptr; }

// Конец штриха: x, y, w, h (int32 LE) + пиксели "до" + пиксели "после"; null - отмена или пустой штрих
JNIEXPORT jbyteArray JNICALL
Java_com_vibetoon_nativebridge_RenderNative_paintEnd(JNIEnv* env, jobject, jlong h, jboolean commit) try {
    if (!h) return nullptr;
    std::vector<uint8_t> out;
    if (!R(h)->paintEnd(commit == JNI_TRUE, out) || out.empty()) return nullptr;
    jbyteArray arr = env->NewByteArray(static_cast<jsize>(out.size()));
    if (!arr) return nullptr;
    env->SetByteArrayRegion(arr, 0, static_cast<jsize>(out.size()), reinterpret_cast<const jbyte*>(out.data()));
    return arr;
} catch (const std::bad_alloc&) { return nullptr; }

// Undo/Redo: прямая перезапись прямоугольника слоя (RGBA premultiplied)
JNIEXPORT jboolean JNICALL
Java_com_vibetoon_nativebridge_RenderNative_paintRestore(JNIEnv* env, jobject, jlong h, jint layerId, jint x, jint y, jint w, jint hh, jbyteArray data) try {
    if (!h) return JNI_FALSE;
    // спринт 65: размер в 64 битах (w * h * 4 в int переполнялся и проходил проверку длины)
    const long long need = vt::pack::rgbaBytes(w, hh);
    if (!data || need < 0 || env->GetArrayLength(data) < need) return JNI_FALSE;
    auto pinnedData = pinBytes(env, data);
    auto* d = pinnedData.get();
    if (!d) return JNI_FALSE;
    const bool ok = R(h)->paintRestore(layerId, x, y, w, hh, reinterpret_cast<const uint8_t*>(d));
    return ok ? JNI_TRUE : JNI_FALSE;
} catch (const std::bad_alloc&) { return JNI_FALSE; }

// 0.8.2: живой показ кисти деформации (LivePatchPolicy): начало, участок (без mip-уровней), конец
JNIEXPORT jboolean JNICALL
Java_com_vibetoon_nativebridge_RenderNative_livePatchBegin(JNIEnv*, jobject, jlong h, jint layerId) try {
    return h && R(h)->livePatchBegin(layerId) ? JNI_TRUE : JNI_FALSE;
} catch (const std::bad_alloc&) { return JNI_FALSE; }

JNIEXPORT jboolean JNICALL
Java_com_vibetoon_nativebridge_RenderNative_livePatch(JNIEnv* env, jobject, jlong h, jint layerId, jint x, jint y, jint w, jint hh, jbyteArray data) try {
    // буфер участка переиспользуется и может быть длиннее участка: нужна только длина w*h*4
    const long long need = vt::pack::rgbaBytes(w, hh);
    if (!h || !data || need < 0 || env->GetArrayLength(data) < need) return JNI_FALSE;
    // без копии всего буфера (GetByteArrayElements на ART копирует перемещаемый массив); только запись в GL внутри
    auto pinnedData = pin(env, data, &JNIEnv::GetPrimitiveArrayCritical, &JNIEnv::ReleasePrimitiveArrayCritical);
    auto* d = pinnedData.get();
    if (!d) return JNI_FALSE;
    const bool ok = R(h)->livePatch(layerId, x, y, w, hh, static_cast<const uint8_t*>(d));
    return ok ? JNI_TRUE : JNI_FALSE;
} catch (const std::bad_alloc&) { return JNI_FALSE; }

JNIEXPORT void JNICALL
Java_com_vibetoon_nativebridge_RenderNative_livePatchEnd(JNIEnv* env, jobject, jlong h, jint layerId, jboolean rebuild) try {
    if (h) R(h)->livePatchEnd(layerId, rebuild == JNI_TRUE);
} catch (const std::bad_alloc&) { reportOom(env); }

JNIEXPORT jint JNICALL
Java_com_vibetoon_nativebridge_RenderNative_replaceTextureChecked(JNIEnv* env, jobject, jlong handle, jint id,
        jint expectedW, jint expectedH, jint width, jint height, jbyteArray data) try {
    if (!handle || !data || width <= 0 || height <= 0 || width > 4096 || height > 4096 ||
        static_cast<int64_t>(width) * height > 4194304 ||
        env->GetArrayLength(data) != static_cast<int64_t>(width) * height * 4) return -1;
    auto pinnedData = pinBytes(env, data);
    auto* pixels = pinnedData.get();
    if (!pixels) return -5;
    const int result = R(handle)->replaceTextureChecked(id, expectedW, expectedH, width, height,
                                                         reinterpret_cast<const uint8_t*>(pixels));
    return result;
} catch (const std::bad_alloc&) { return -5; }

JNIEXPORT void JNICALL
Java_com_vibetoon_nativebridge_RenderNative_beginExport(JNIEnv* env, jobject, jlong h, jint w, jint hh) try {
    if (!h) return;
    R(h)->beginExport(w, hh);
} catch (const std::bad_alloc&) { reportOom(env); }

JNIEXPORT void JNICALL
Java_com_vibetoon_nativebridge_RenderNative_endExport(JNIEnv* env, jobject, jlong h) try {
    if (!h) return;
    R(h)->endExport();
} catch (const std::bad_alloc&) { reportOom(env); }

JNIEXPORT jbyteArray JNICALL
Java_com_vibetoon_nativebridge_RenderNative_captureFrame(JNIEnv* env, jobject, jlong h, jint w, jint hh, jboolean transparent, jint flags) try {
    if (!h) return nullptr;
    std::vector<uint8_t> px;
    if (!R(h)->captureFrame(w, hh, transparent == JNI_TRUE, px, flags)) return nullptr;
    jbyteArray arr = env->NewByteArray(static_cast<jsize>(px.size()));
    if (!arr) return nullptr;
    env->SetByteArrayRegion(arr, 0, static_cast<jsize>(px.size()), reinterpret_cast<const jbyte*>(px.data()));
    return arr;
} catch (const std::bad_alloc&) { return nullptr; }

// Пакет 29: снимок прямо в текстуру [id] (формы символов для экспорта): 1 - готово, 0 - текстуры участников ещё
// грузятся (kCaptureStrict), -1 - ошибка, -2 - не хватает бюджета памяти текстур.
JNIEXPORT jint JNICALL
Java_com_vibetoon_nativebridge_RenderNative_captureToTexture(JNIEnv*, jobject, jlong h, jint id, jint w, jint hh, jboolean transparent, jint flags) try {
    if (!h) return -1;
    return R(h)->captureToTexture(id, w, hh, transparent == JNI_TRUE, flags);
} catch (const std::bad_alloc&) { return -2; }

JNIEXPORT jint JNICALL
Java_com_vibetoon_nativebridge_RenderNative_readPixel(JNIEnv*, jobject, jlong h, jint x, jint y) try {
    if (!h) return 0;
    return R(h)->readPixel(x, y);
} catch (const std::bad_alloc&) { return 0; }

JNIEXPORT jboolean JNICALL
Java_com_vibetoon_nativebridge_RenderNative_drawFrame(JNIEnv*, jobject, jlong h) try {
    if (!h) return JNI_FALSE;
    return R(h)->drawFrame() ? JNI_TRUE : JNI_FALSE;
} catch (const std::bad_alloc&) { return JNI_FALSE; }

// Метрики последнего кадра: [нарисовано, отсечено, эффектов в рамке, проходов эффектов, эффектов из кэша,
// без текстуры, групп из кэша поддерева (пакет 27)]
JNIEXPORT jintArray JNICALL
Java_com_vibetoon_nativebridge_RenderNative_frameStats(JNIEnv* env, jobject, jlong h) try {
    if (!h) return nullptr;
    const vt::FrameStats& s = R(h)->lastStats();
    const jint v[9] = {s.drawn, s.culled, s.scissoredFx, s.fxPasses, s.fxCached, s.missing, s.groupCached, s.groupFxPasses, s.scissoredGroups};
    jintArray out = env->NewIntArray(9);
    if (out) env->SetIntArrayRegion(out, 0, 9, v);
    return out;
} catch (const std::bad_alloc&) { reportOom(env); return nullptr; }

}  // extern "C"
