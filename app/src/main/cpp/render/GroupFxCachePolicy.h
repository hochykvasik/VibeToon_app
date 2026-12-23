// 0.8.34: кэш результата эффектов группы (размытие и другие шейдерные эффекты группы целиком).
// Чистые функции без GL: проверяются нативным тестом в CI (app/src/test/cpp/GroupFxCachePolicyTest.cpp).
//
// Было (спринт 50): группа с эффектами никогда не бралась из кэша поддерева (groupfx::cacheable = база && !эффекты) -
// на каждом кадре Play содержимое группы перерисовывалось в буфер, затем шла вся цепочка проходов эффекта на весь
// экран (размытие - 41 выборка на пиксель). Сцена из ~10 слоёв с сетками глаз/ушей и размытием группы «замирала».
//
// Стало: результат ПОСЛЕ эффектов сохраняется в экранный FBO кэша групп (тот же бюджет и те же правила стабильности,
// что у кэша поддеревьев GroupCachePolicy.h). Ключ записи = хэш содержимого поддерева (слои, текстуры и их версии,
// сетки/Warp/перспектива/пины, эффекты вложенных узлов, вид, размер экрана) + id группы + записи её эффектов
// (тип, параметры, время). Время у статичных эффектов (Blur, Glow, Shadow, цвет) всегда 0 (EffectMath.usesTime), поэтому
// неизменная группа с размытием на Play считается один раз; анимированный радиус, движущийся слой внутри или эффект,
// зависящий от времени, меняют ключ - пересчёт (и такая запись не копится: хэш не повторяется kStableFrames кадров).
// Своя прозрачность и режим наложения группы применяются при наложении и в ключ не входят.
// Группа с «Маской по слою» (своей или внутри) не кэшируется, как и раньше.
#pragma once
#include <cstddef>
#include <cstdint>

#include "render/GroupCachePolicy.h"

namespace vt {
namespace groupfxcache {

// Метка «у ключа есть эффекты группы» (ключ без эффектов и с пустой цепочкой не совпадают).
constexpr uint64_t kFxTag = 0x9e3779b97f4a7c15ull;

// Можно ли брать группу из кэша: эффекты больше не запрещают кэш.
constexpr bool cacheable(bool baseCacheable, bool /*effects*/) { return baseCacheable; }

// Сколько слоёв нужно группе для записи: группа с эффектами окупает FBO и с одним слоем (проходы эффекта дороже
// одного наложения), без эффектов - прежний порог GroupCachePolicy::kMinLayers.
constexpr int minLayers(bool effects) { return effects ? 1 : groupcache::kMinLayers; }

inline bool eligible(bool isolated, int groupMaskFlags, bool subtreeHasMask, int layerCount, bool effects) {
    return isolated && groupMaskFlags == 0 && !subtreeHasMask && layerCount >= minLayers(effects);
}

// Ключ записи: хэш содержимого [subtree] + id группы + записи её эффектов ([records] по [stride] float).
inline uint64_t withEffects(uint64_t subtree, int groupId, const float* records, size_t count, size_t stride) {
    using namespace groupcache;
    uint64_t h = mix(subtree, kFxTag);
    h = mixInt(h, groupId);
    h = mix(h, static_cast<uint64_t>(count));
    for (size_t i = 0; i < count; ++i) h = mixFloats(h, records + i * stride, stride);
    return h;
}

// 0.8.40: предвычисленный хэш геометрии сетки слоя (считается один раз в setMeshes, в subtreeHash подмешивается за O(1)
// вместо повторного обхода тысяч вершин и индексов во вложенных группах и копиях «Отголосков кадров»).
inline uint64_t meshHash(const float* verts, size_t vertFloats, const uint16_t* idx, size_t idxCount) {
    using namespace groupcache;
    uint64_t h = mix(kFnvBasis, static_cast<uint64_t>(vertFloats));
    if (verts && vertFloats > 0) h = mixFloats(h, verts, vertFloats);
    h = mix(h, static_cast<uint64_t>(idxCount));
    if (idx) {
        for (size_t i = 0; i < idxCount; ++i) h = mixInt(h, static_cast<int>(idx[i]));
    }
    return h;
}

// Модель для теста: группа с эффектом по кадрам - сколько раз шли проходы эффекта.
struct Sim {
    groupcache::State st;
    int fxRuns = 0, reuses = 0;
    groupcache::Action frame(uint64_t key, int w = 100, int h = 100, bool canKeep = true, bool missing = false) {
        st.used = false;
        const groupcache::Action a = groupcache::decide(st, key, w, h, canKeep);
        if (a == groupcache::Action::Reuse) { groupcache::reused(st); ++reuses; return a; }
        ++fxRuns;
        // недогруженные текстуры внутри - результат неполный, не сохраняется (как у кэша поддеревьев)
        groupcache::drawn(st, key, w, h, a == groupcache::Action::DrawAndKeep && !missing);
        return a;
    }
};

}  // namespace groupfxcache
}  // namespace vt
