// Нативный тест рамки проходов эффектов группы и предела выборок превью (0.8.39).
#include "render/GroupFxBounds.h"
#include "render/BlurTapPolicy.h"
#include "render/TexAlias.h"
#include "render/CropPolicy.h"
#include <cassert>
#include <cmath>
#include <cstdio>

using namespace vt;
using namespace vt::groupbounds;

static bool near(float a, float b) { return std::fabs(a - b) < 1e-3f; }

int main() {
    const float view[6] = {1.f, 0.f, 0.f, 1.f, 0.f, 0.f};   // холст = экран
    // два листа 100x100 в (10,10) и (300,50): рамка - их объединение
    {
        Acc a;
        const float m1[6] = {100.f, 0.f, 0.f, 100.f, 10.f, 10.f};
        const float m2[6] = {100.f, 0.f, 0.f, 100.f, 300.f, 50.f};
        addLeaf(a, view, m1, false, nullptr, 0, 4, 0.f);
        addLeaf(a, view, m2, false, nullptr, 0, 4, 0.f);
        ScreenRect r; bool empty = true;
        assert(workRect(a, 20.f, 1000.f, 1000.f, r, empty) && !empty);
        // охват цепочки 20 + запас 2
        assert(near(r.x0, 0.f) && near(r.y0, 0.f) && near(r.x1, 422.f) && near(r.y1, 172.f));
    }
    // сетка выходит за квадрат слоя: рамка - по вершинам (u+dx, v+dy), а не по квадрату
    {
        Acc a;
        const float m[6] = {100.f, 0.f, 0.f, 100.f, 200.f, 200.f};
        const float verts[] = {-0.5f, 0.f, 0.f, 0.f,   1.f, 0.f, 1.f, 0.f,   0.f, 1.5f, 0.f, 1.f,   1.f, 1.f, 1.f, 1.f};
        addLeaf(a, view, m, false, verts, sizeof(verts) / sizeof(float), 4, 0.f);
        ScreenRect r; bool empty = true;
        assert(workRect(a, 0.f, 1000.f, 1000.f, r, empty) && !empty);
        assert(near(r.x0, 148.f) && near(r.y0, 198.f) && near(r.x1, 302.f) && near(r.y1, 352.f));
    }
    // собственные эффекты листа и вложенной группы расширяют рамку
    {
        Acc a;
        const float m[6] = {10.f, 0.f, 0.f, 10.f, 500.f, 500.f};
        addLeaf(a, view, m, false, nullptr, 0, 4, 5.f);
        addNestedReach(a, 7.f);
        ScreenRect r; bool empty = true;
        assert(workRect(a, 1.f, 1000.f, 1000.f, r, empty) && !empty);
        assert(near(r.x0, 500.f - 5.f - 7.f - 1.f - 2.f) && near(r.x1, 510.f + 5.f + 7.f + 1.f + 2.f));
    }
    // неизвестная деформация, эффект на весь кадр у листа/группы/цепочки - без ограничения (как раньше)
    {
        const float m[6] = {10.f, 0.f, 0.f, 10.f, 0.f, 0.f};
        ScreenRect r; bool empty = false;
        Acc a; addLeaf(a, view, m, true, nullptr, 0, 4, 0.f); assert(!workRect(a, 0.f, 100.f, 100.f, r, empty));
        Acc b; addLeaf(b, view, m, false, nullptr, 0, 4, -1.f); assert(!workRect(b, 0.f, 100.f, 100.f, r, empty));
        Acc c; addLeaf(c, view, m, false, nullptr, 0, 4, 0.f); addNestedReach(c, -1.f); assert(!workRect(c, 0.f, 100.f, 100.f, r, empty));
        Acc d; addLeaf(d, view, m, false, nullptr, 0, 4, 0.f); assert(!workRect(d, -1.f, 100.f, 100.f, r, empty));
        Acc e; const float bad[] = {NAN, 0.f, 0.f, 0.f}; addLeaf(e, view, m, false, bad, 4, 4, 0.f); assert(!workRect(e, 0.f, 100.f, 100.f, r, empty));
    }
    // пусто / вне цели - проходов нет
    {
        ScreenRect r; bool empty = false;
        Acc a; assert(workRect(a, 3.f, 100.f, 100.f, r, empty) && empty);
        Acc b; const float m[6] = {10.f, 0.f, 0.f, 10.f, 500.f, 500.f};
        addLeaf(b, view, m, false, nullptr, 0, 4, 0.f);
        empty = false; assert(workRect(b, 3.f, 100.f, 100.f, r, empty) && empty);
    }
    // масштаб вида учитывается (view * m)
    {
        const float v2[6] = {2.f, 0.f, 0.f, 2.f, 10.f, 20.f};
        const float m[6] = {50.f, 0.f, 0.f, 50.f, 0.f, 0.f};
        Acc a; addLeaf(a, v2, m, false, nullptr, 0, 4, 0.f);
        ScreenRect r; bool empty = true;
        assert(workRect(a, 0.f, 1000.f, 1000.f, r, empty));
        assert(near(r.x0, 8.f) && near(r.y0, 18.f) && near(r.x1, 112.f) && near(r.y1, 122.f));
    }
    // предел выборок превью: экспорт/снимок - без предела; редактор - по уровню
    {
        using namespace vt::blurtaps;
        assert(previewCap(0, false, false) == 0);
        assert(previewCap(1, false, false) == kPreviewCapLight && previewCap(2, false, false) == kPreviewCapHeavy);
        assert(previewCap(2, true, false) == 0 && previewCap(1, false, true) == 0);
        assert(cappedTaps(32.f, 0) == 160 && cappedTaps(32.f, 48) == 48 && cappedTaps(5.f, 48) == 40);
        assert(cappedTaps(32.f, previewCap(2, true, false)) == 160);   // экспорт - полный бюджет
    }
    // 0.8.39: деформированный символ (Mesh/Warp/Perspective) со сменой поз: M остаётся полным, uUvRect + uCrop
    // переводят координаты вершин полного квадрата в под-прямоугольник текущей формы
    {
        const float pose1[4] = {0.4f, 0.5f, 0.2f, 0.1f};
        float uvb[4], cropOut[4], uvr[4];
        assert(texalias::deformedUv(pose1, nullptr, uvb, cropOut));
        croppolicy::uvRect(uvb, uvr);
        assert(near(cropOut[0], 0.f) && near(cropOut[1], 0.f) && near(cropOut[2], 1.f) && near(cropOut[3], 1.f));
        assert(uvr[2] > 0.f && uvr[3] > 0.f);
        // углы и центр позы 1 попадают в (0,0), (1,1) и (0.5, 0.5) текстуры формы - ровно как texalias::toForm
        auto evalUv = [&](float u, float v, float& ox, float& oy) {
            ox = uvr[0] + u * uvr[2]; oy = uvr[1] + v * uvr[3];
        };
        float x, y, su, sv;
        evalUv(0.4f, 0.5f, x, y); assert(near(x, 0.f) && near(y, 0.f));
        evalUv(0.6f, 0.6f, x, y); assert(near(x, 1.f) && near(y, 1.f));
        evalUv(0.5f, 0.55f, x, y); assert(texalias::toForm(0.5f, 0.55f, pose1, su, sv) && near(x, su) && near(y, sv));
        // точка вне позы (например (0.2, 0.2)) отсекается uCrop
        evalUv(0.2f, 0.2f, x, y); assert(!croppolicy::inside(cropOut, x, y));
        // смена на более широкую позу 2 на той же сетке [0,1]²
        const float pose2[4] = {0.3f, 0.45f, 0.4f, 0.25f};
        assert(texalias::deformedUv(pose2, nullptr, uvb, cropOut));
        croppolicy::uvRect(uvb, uvr);
        evalUv(0.3f, 0.45f, x, y); assert(near(x, 0.f) && near(y, 0.f));
        evalUv(0.7f, 0.7f, x, y); assert(near(x, 1.f) && near(y, 1.f));
        // с обрезкой экземпляра: видимая область сужается, а обрезка мимо формы возвращает false
        const float crop[4] = {0.45f, 0.5f, 0.55f, 0.6f};
        assert(texalias::deformedUv(pose1, crop, uvb, cropOut));
        assert(near(cropOut[0], 0.25f) && near(cropOut[2], 0.75f));
        const float missCrop[4] = {0.0f, 0.0f, 0.2f, 0.2f};
        assert(!texalias::deformedUv(pose1, missCrop, uvb, cropOut));
    }
    // 0.8.40: очистка FBO ограниченной группы шире рабочей рамки на охват выборки + 4 px и не выходит за экран
    {
        ScreenRect work; work.x0 = 100.f; work.y0 = 100.f; work.x1 = 200.f; work.y1 = 150.f;
        ScreenRect c = clearRect(work, 10.f, 1000.f, 1000.f);
        assert(c.x0 <= 86.f && c.y0 <= 86.f && c.x1 >= 214.f && c.y1 >= 164.f);
        ScreenRect edge; edge.x0 = 0.f; edge.y0 = 0.f; edge.x1 = 50.f; edge.y1 = 50.f;
        ScreenRect ce = clearRect(edge, 1000.f, 300.f, 200.f);
        assert(ce.x0 >= 0.f && ce.y0 >= 0.f && ce.x1 <= 300.f && ce.y1 <= 200.f && !ce.empty());
        ScreenRect cn = clearRect(work, std::nanf(""), 1000.f, 1000.f);
        assert(cn.x0 <= 96.f && cn.x1 >= 204.f);
    }
    std::puts("GroupFxBoundsTest OK");
    return 0;
}
