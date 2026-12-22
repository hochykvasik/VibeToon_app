#pragma once
// Формы символов: экземпляр рисуется текстурой формы, обрезанной по содержимому и лежащей в под-прямоугольнике
// своего квадрата. Чистые функции (без GL): проверяются нативным тестом.
namespace vt {
namespace texalias {

// rect = x, y, w, h в долях единичного квадрата слоя (строка 0 текстуры = верх слоя).
inline bool isFull(const float rect[4]) {
    return rect[0] == 0.f && rect[1] == 0.f && rect[2] == 1.f && rect[3] == 1.f;
}

// Матрица слоя m (a, b, c, d, tx, ty: точка = m * (u, v)) -> матрица под-прямоугольника: точка = m * (x + u*w, y + v*h).
inline void subRect(const float m[6], const float rect[4], float out[6]) {
    out[0] = m[0] * rect[2]; out[1] = m[1] * rect[2];
    out[2] = m[2] * rect[3]; out[3] = m[3] * rect[3];
    out[4] = m[0] * rect[0] + m[2] * rect[1] + m[4];
    out[5] = m[1] * rect[0] + m[3] * rect[1] + m[5];
}

// (u, v) квадрата слоя -> координаты внутри формы; false - точка вне формы (пусто, попадания нет).
inline bool toForm(float u, float v, const float rect[4], float& su, float& sv) {
    if (!(rect[2] > 0.f && rect[3] > 0.f)) return false;
    su = (u - rect[0]) / rect[2];
    sv = (v - rect[1]) / rect[3];
    return su >= 0.f && su < 1.f && sv >= 0.f && sv < 1.f;
}

// 0.5.2: запасная текстура «скрыть» - нет основной текстуры, слой не рисуется (не падает на свою текстуру). Призрак
// кальки при Play показывает рисунок только из текстуры Play именно этого рисунка: своя текстура места призрака может
// хранить чужой (прошлый) рисунок - раньше он и был «опаздывающим» призраком. Значение совпадает с Kotlin OnionPlayback.HIDE.
constexpr int kHideWhenMissing = -2;
inline bool hideWhenMissing(int fallback) { return fallback == kHideWhenMissing; }

// Вырожденный прямоугольник (нет данных) - весь квадрат.
inline void sanitize(float rect[4]) {
    if (!(rect[2] > 1e-6f && rect[3] > 1e-6f)) { rect[0] = rect[1] = 0.f; rect[2] = rect[3] = 1.f; }
}

// 0.8.39: деформированный экземпляр символа (Mesh / Warp / Perspective). Его сетка задана на полном квадрате [0, 1]²
// экземпляра (или его рамке обрезки crop = l, t, r, b), а текстура формы покрывает под-прямоугольник rect = x, y, w, h.
// Нельзя сжимать матрицу M до subRect (иначе вся сетка сожмётся в под-прямоугольник позы и порвётся при смене позы):
// матрица M остаётся полной, а координаты квадрата переводятся в текстуру формы через uUvRect (uvBounds = l, t, r, b
// для croppolicy::uvRect) и отсекаются рамкой cropOut = [0..1] ∩ formCrop в шейдере (uCrop).
// false - видимая область пуста (рамка обрезки целиком мимо формы).
inline bool deformedUv(const float rect[4], const float* crop, float uvBounds[4], float cropOut[4]) {
    if (!(rect[2] > 1e-6f && rect[3] > 1e-6f)) return false;
    float r2[4] = {rect[0], rect[1], rect[2], rect[3]};
    float fc[4] = {0.f, 0.f, 1.f, 1.f};
    if (crop) {
        const float cw = crop[2] - crop[0], ch = crop[3] - crop[1];
        if (!(cw > 1e-6f && ch > 1e-6f)) return false;
        r2[0] = (rect[0] - crop[0]) / cw; r2[1] = (rect[1] - crop[1]) / ch;
        r2[2] = rect[2] / cw;             r2[3] = rect[3] / ch;
        fc[0] = (crop[0] - rect[0]) / rect[2]; fc[1] = (crop[1] - rect[1]) / rect[3];
        fc[2] = (crop[2] - rect[0]) / rect[2]; fc[3] = (crop[3] - rect[1]) / rect[3];
    }
    if (!(r2[2] > 1e-6f && r2[3] > 1e-6f)) return false;
    cropOut[0] = fc[0] > 0.f ? fc[0] : 0.f;
    cropOut[1] = fc[1] > 0.f ? fc[1] : 0.f;
    cropOut[2] = fc[2] < 1.f ? fc[2] : 1.f;
    cropOut[3] = fc[3] < 1.f ? fc[3] : 1.f;
    if (!(cropOut[2] > cropOut[0] && cropOut[3] > cropOut[1])) return false;
    uvBounds[0] = -r2[0] / r2[2];
    uvBounds[1] = -r2[1] / r2[3];
    uvBounds[2] = (1.f - r2[0]) / r2[2];
    uvBounds[3] = (1.f - r2[1]) / r2[3];
    return true;
}

}  // namespace texalias
}  // namespace vt
