// 0.8.39: экранная рамка содержимого группы для проходов эффектов группы (Motion Blur, Glow, Blur... на группе).
// Чистые функции без GL: нативный тест в CI (app/src/test/cpp/GroupFxBoundsTest.cpp).
//
// Было (спринт 50): проходы эффектов группы - на ВСЮ цель: рендерер не знал рамку группы. На экране 3K (Xiaomi Pad 7,
// 3200 x 2136) каждый проход Motion Blur группы - 24 выборки на ~6.8 млн пикселей, даже если персонаж занимает четверть
// экрана; группа с отголосками кадров не попадает в кэш групп (поза копий меняется каждый кадр) - проходы каждый кадр.
// Стало: рамка = объединение рамок листьев поддерева (слой без деформаций - его квадрат, слой с сеткой - AABB вершин
// сетки) + охват их собственных эффектов + охват эффектов вложенных групп; проходы группы - только в этой рамке плюс
// охват цепочки группы (scissor). Буферы очищаются целиком, как раньше: вне рамки результат - нули (как у слоя), кэш
// группы и наложение не видят мусора пула.
// Инвариант: рамка не меньше того, что группа реально рисует; при сомнении (Warp, перспектива, турбулентность, эффект,
// зависящий от всего кадра) - «без ограничения» (как раньше, вся цель).
#pragma once
#include "render/LayerBounds.h"
#include <cmath>
#include <cstddef>

namespace vt {
namespace groupbounds {

// Накопитель рамки: unbounded - ограничить нельзя (проходы на всю цель).
struct Acc {
    ScreenRect r{};
    bool any = false;
    bool unbounded = false;
    float extra = 0.f;   // охват эффектов вложенных групп (пиксели экрана) - добавляется ко всей рамке
};

inline void add(Acc& a, const ScreenRect& r) {
    if (a.unbounded || r.empty()) return;
    if (!a.any) { a.r = r; a.any = true; return; }
    a.r.x0 = std::fmin(a.r.x0, r.x0); a.r.y0 = std::fmin(a.r.y0, r.y0);
    a.r.x1 = std::fmax(a.r.x1, r.x1); a.r.y1 = std::fmax(a.r.y1, r.y1);
}

// AABB позиций вершин сетки в единицах квадрата слоя: verts - по [stride] float на вершину, позиция - первые два.
inline bool meshUnitBox(const float* verts, size_t floats, size_t stride, float out[4]) {
    if (!verts || stride < 2 || floats < stride) return false;
    float x0 = 1e30f, y0 = 1e30f, x1 = -1e30f, y1 = -1e30f;
    for (size_t i = 0; i + 1 < floats; i += stride) {
        const float x = verts[i], y = verts[i + 1];
        if (!std::isfinite(x) || !std::isfinite(y)) return false;
        x0 = std::fmin(x0, x); y0 = std::fmin(y0, y); x1 = std::fmax(x1, x); y1 = std::fmax(y1, y);
    }
    if (!(x1 >= x0 && y1 >= y0)) return false;
    out[0] = x0; out[1] = y0; out[2] = x1; out[3] = y1;
    return true;
}

// Матрица слоя [m] (квадрат 0..1 -> холст), суженная/расширенная до прямоугольника [box] в единицах квадрата.
inline void boxMatrix(const float m[6], const float box[4], float out[6]) {
    const float sx = box[2] - box[0], sy = box[3] - box[1];
    out[0] = m[0] * sx; out[1] = m[1] * sx;
    out[2] = m[2] * sy; out[3] = m[3] * sy;
    out[4] = m[4] + m[0] * box[0] + m[2] * box[1];
    out[5] = m[5] + m[1] * box[0] + m[3] * box[1];
}

// Лист поддерева: [deformUnknown] - Warp/перспектива/турбулентность (рамку не знаем), [mesh] - вершины сетки или null,
// [reachPx] - охват собственных эффектов листа в пикселях экрана (< 0 - зависит от всего кадра).
inline void addLeaf(Acc& a, const float view[6], const float m[6], bool deformUnknown, const float* mesh, size_t meshFloats,
                    size_t stride, float reachPx) {
    if (a.unbounded) return;
    if (deformUnknown || reachPx < 0.f || !std::isfinite(reachPx)) { a.unbounded = true; return; }
    ScreenRect r;
    if (mesh) {
        float box[4];
        if (!meshUnitBox(mesh, meshFloats, stride, box)) { a.unbounded = true; return; }
        float mm[6];
        boxMatrix(m, box, mm);
        r = layerScreenRect(view, mm);
    } else {
        r = layerScreenRect(view, m);
    }
    if (!std::isfinite(r.x0) || !std::isfinite(r.y0) || !std::isfinite(r.x1) || !std::isfinite(r.y1)) { a.unbounded = true; return; }
    add(a, reachPx > 0.f ? expand(r, reachPx) : r);
}

// Вложенная группа с эффектами: её охват (пиксели экрана) расширяет всю рамку (с запасом: все листья, а не только её).
inline void addNestedReach(Acc& a, float reachPx) {
    if (a.unbounded) return;
    if (reachPx < 0.f || !std::isfinite(reachPx)) { a.unbounded = true; return; }
    a.extra += reachPx;
}

// Итоговая рабочая область проходов цепочки группы с охватом [chainPx] в цели w x h. false - ограничить нельзя
// (проходы на всю цель). [empty] - содержимого нет (листьев нет или всё за пределами цели).
inline bool workRect(const Acc& a, float chainPx, float w, float h, ScreenRect& out, bool& empty) {
    empty = false;
    if (a.unbounded || chainPx < 0.f || !std::isfinite(chainPx)) return false;
    if (!a.any) { empty = true; out = {}; return true; }
    const ScreenRect g = expand(a.r, a.extra + chainPx + 2.f);
    if (outsideTarget(g, w, h)) { empty = true; out = {}; return true; }
    out = intersect(g, w, h);
    return true;
}

// 0.8.40: область предварительной очистки FBO для ограниченной группы: шире рабочей рамки [work] на охват выборки
// [padPx] + 4 px запаса, чтобы выборки Blur / Motion / Glow за краем [work] читали прозрачные нули, а не мусор пула.
inline ScreenRect clearRect(const ScreenRect& work, float padPx, float w, float h) {
    const float extra = (std::isfinite(padPx) && padPx > 0.f ? padPx : 0.f) + 4.f;
    return intersect(expand(work, extra), w, h);
}

}  // namespace groupbounds
}  // namespace vt
