// Нативный тест кэша результата эффектов группы (0.8.34).
#include "render/GroupFxCachePolicy.h"
#include <cassert>
#include <cstdio>

using namespace vt;
using namespace vt::groupfxcache;

static uint64_t keyFor(float radius, float time, uint64_t content = 42) {
    // запись эффекта: тип, 8 параметров, время (как pack::kFxStride = 10 у первых полей)
    const float rec[10] = {7.f, radius, 0.f, 0.f, 0.f, 0.f, 0.f, 0.f, 0.f, time};
    return withEffects(content, 5, rec, 1, 10);
}

int main() {
    static_assert(cacheable(true, true) && cacheable(true, false) && !cacheable(false, true), "effects no longer block the cache");
    static_assert(minLayers(true) == 1 && minLayers(false) == groupcache::kMinLayers, "fx group pays off with one layer");
    assert(eligible(true, 0, false, 1, true));
    assert(!eligible(true, 0, false, 1, false));
    assert(!eligible(true, 4, false, 3, true));    // своя маска
    assert(!eligible(true, 0, true, 3, true));     // маска внутри
    assert(!eligible(false, 0, false, 3, true));

    // Play 60 кадров неподвижной группы с Blur: проходы эффекта - 2 раза (кадр N, затем повтор -> сохранение), дальше кэш
    Sim s;
    for (int i = 0; i < 60; ++i) s.frame(keyFor(12.f, 0.f));
    assert(s.fxRuns == 2 && s.reuses == 58);

    // другой радиус, другое содержимое, другой id - другой ключ
    assert(keyFor(12.f, 0.f) != keyFor(13.f, 0.f));
    assert(keyFor(12.f, 0.f) != keyFor(12.f, 0.f, 43));
    const float rec[10] = {7.f, 12.f, 0.f, 0.f, 0.f, 0.f, 0.f, 0.f, 0.f, 0.f};
    assert(withEffects(42, 5, rec, 1, 10) != withEffects(42, 6, rec, 1, 10));
    assert(withEffects(42, 5, rec, 1, 10) != withEffects(42, 5, rec, 0, 10));
    assert(withEffects(42, 5, rec, 0, 10) != 42u);

    // смена радиуса: один пересчёт и снова кэш
    const int before = s.fxRuns;
    for (int i = 0; i < 10; ++i) s.frame(keyFor(20.f, 0.f));
    assert(s.fxRuns - before == 2);

    // эффект, зависящий от времени (время меняется каждый кадр): всегда пересчёт, запись не копится
    Sim t;
    for (int i = 0; i < 30; ++i) t.frame(keyFor(12.f, i / 24.f));
    assert(t.fxRuns == 30 && t.reuses == 0 && !t.st.hasCache);

    // анимированное содержимое (движется слой внутри): пересчёт каждый кадр, без записи
    Sim m;
    for (int i = 0; i < 30; ++i) m.frame(keyFor(12.f, 0.f, 1000u + static_cast<uint64_t>(i)));
    assert(m.fxRuns == 30 && !m.st.hasCache);

    // недогруженная текстура внутри - не сохраняем, после догрузки - сохраняем
    Sim u;
    for (int i = 0; i < 5; ++i) u.frame(keyFor(12.f, 0.f), 100, 100, true, true);
    assert(!u.st.hasCache && u.reuses == 0);
    u.frame(keyFor(12.f, 0.f));
    assert(u.st.hasCache);

    // смена размера экрана (поворот, экспорт) - запись не берётся
    Sim r;
    for (int i = 0; i < 3; ++i) r.frame(keyFor(12.f, 0.f), 100, 100);
    assert(r.frame(keyFor(12.f, 0.f), 200, 100) != groupcache::Action::Reuse);

    // бюджет не позволяет - пересчёт без записи
    Sim b;
    for (int i = 0; i < 5; ++i) b.frame(keyFor(12.f, 0.f), 100, 100, false);
    assert(b.fxRuns == 5 && !b.st.hasCache);

    // 0.8.40: хэш сетки детерминирован и меняется от сдвига вершины и порядка индексов
    {
        const float v1[6] = {0.f, 0.f, 1.f, 0.f, 0.f, 1.f};
        const float v2[6] = {0.f, 0.f, 1.f, 0.f, 0.f, 1.01f};
        const uint16_t i1[3] = {0, 1, 2};
        const uint16_t i2[3] = {0, 2, 1};
        assert(meshHash(v1, 6, i1, 3) == meshHash(v1, 6, i1, 3));
        assert(meshHash(v1, 6, i1, 3) != meshHash(v2, 6, i1, 3));
        assert(meshHash(v1, 6, i1, 3) != meshHash(v1, 6, i2, 3));
        assert(meshHash(nullptr, 0, nullptr, 0) != meshHash(v1, 6, i1, 3));
    }

    std::puts("GroupFxCachePolicyTest OK");
    return 0;
}
