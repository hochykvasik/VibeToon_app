# VibeToon — карта архитектуры (по коду)

Статус: снимок на ветке `arena/7ca37d15-vibetoon-app`, HEAD `9354b2e`. Документ составлен по чтению исходного кода. Старые заметки в `docs/architecture/*.md` сверены с кодом, и расхождения помечены. Числа — на момент снимка; при изменении кода их нужно обновлять. Вся информация в этом документе — факт по коду, а не намерения. Где проверка не проводилась, это указано явно.

Легенда путей: `J` = `app/src/main/java/com/vibetoon/`, `C` = `app/src/main/cpp/`, `T` = `app/src/test/`.

---

## 0. Масштаб и точки входа

| Что | Значение |
|---|---|
| Kotlin (main) | ~113.8k строк |
| C++/H (main) | ~24.7k строк |
| Тестовых `.kt` | 395 файлов, 3608 `@Test` |
| Нативных тестов | 30 файлов `app/src/test/cpp` |
| Тестов, читающих исходники строками | 177 файлов (см. §4.5) |
| Крупнейшие файлы | `J/ui/MainViewModel.kt` 25 006 строк; `J/ui/shell/EditorShell.kt` 3 588; `J/ui/MainScreen.kt` 2 030; `C/render/Renderer.cpp` 3 416; `C/render/Paint.cpp` 1 720; `J/domain/anim/PadPhysics.kt` 1 163 |

Точка входа: `MainActivity` → `MainScreen` (Compose). Состояние — `MainViewModel` (один большой класс, ~25k строк). Холст — `EditorCanvas` (`J/ui/MainScreen.kt` L676) внутри `AndroidView` → `VtGLSurfaceView` (`J/render/VtGLSurfaceView.kt`), который держит GL-поток и рендерер.

Пакеты `J/domain/` (число файлов): `anim` 100, `project` 90, `ui` 48, `raster` 43, `paint` 43, `render` 31, `export` 18, `perf` 16, `element` 8.

Слои приложения:

```
Compose UI (MainScreen, EditorShell, *Dialog, ParamPadOverlay)
  │  StateFlow, вызовы методов
MainViewModel  (undo/redo, pushScene, инструменты, экспорт)
  │  domain/*  (чистая Kotlin-логика: SceneBuilder, EffectMath, PadStudio, …)
  │  SceneData / RenderNative (JNI, 64 external-функции)
C++ Renderer (render/Renderer.cpp, Paint.cpp, UploadQueue.cpp, *Policy.h)
  └─ EGL/GLES 3 (Adreno 732 на Xiaomi Pad 7 — проверено на устройстве)
```

JNI: `J/nativebridge/RenderNative.kt` объявляет 64 `external fun`; реализации — `C/render/RenderBridge.cpp` (70 `Java_com_vibetoon_…`) и `C/…/PsdBridge.cpp`. Шейдеры встроены строками прямо в `.cpp` (`Renderer.cpp` `kVertex` L44, `kFragFx` L249, диспетчер `uMode` L448–734; `Paint.cpp` `kDabVert` L25, `kDabFrag` L138).

---

## 1. Проект, форматы, совместимость, резервные копии

### 1.1 Папка проекта
`<root>/<id>/`: `project.json`, `assets/source.psd`, `assets/*`, `thumbnail.png`.

`J/data/ProjectRepository.kt`:
- `dir` L26 — путь папки проекта;
- `save` L113; `saveWithRasterVersion` L143;
- `duplicate` L189 (копирование проекта целиком);
- `exportBackup` L267; `importProject` L305.

### 1.2 `project.json` (модель и версия)
- `J/domain/project/ProjectJson.kt`: `VERSION = 8`. Версия при чтении **выводится по полям**: присутствие `stackOrder` → 8; `scenes` → 7/6; `pivots` → 5; `denseWarps` → 4. Функции `decode` (~L249) и `decodeMeta` (~L194).
- `J/domain/project/ProjectModels.kt`: `ProjectMeta` L12; `ProjectData` L260 (~25 полей); `Bone` L50.
- Совместимость: поля добавляются с умолчаниями (`emptyMap()`, `null`), старые записи читаются без миграции.

### 1.3 `.tsproj` (ZIP-архив проекта)
- `J/domain/project/ProjectArchive.kt`: `FORMAT = 2`; `NEWER_VERSION` выбрасывается, если `version > VERSION`; `prepareJson` ~L306; `unzip` ~L100.
- Лимиты защиты: 50 000 записей и 4 GB распакованного объёма.
- **Важно:** `.tsproj` и резервная копия не создаются автоматически при каждом сохранении. Пользователь сохраняет вручную (см. §1.5).

### 1.4 `.vtelem` (элемент-библиотека)
- `J/domain/element/ElementArchive.kt`: `FORMAT_VERSION = 1`, `EXT = "vtelem"`, `NEWER_VERSION`. Внутри: `PREVIEW = "preview.png"`, `project.json` той же модели и версии, что проект, и все файлы `assets/` **в исходном качестве** (без пережатия). Шрифты передаются отдельно (`fonts`).
- `ElementManifest.kt` — манифест; `ElementStore.kt` — список элементов; `ElementInsert.kt`, `ElementInsertPerf.kt` — вставка; `ElementPreview.kt` — превью.
- `ElementStore.list()` кэширует записи по штампу `(lastModified project.json, length, lastModified assets)`. Кэш только в памяти процесса.

### 1.5 Резервная копия
- `J/domain/project/BackupMath.kt`: `manifest()` = `{"app":"VibeToon","format":1}`.
- `MainViewModel.exportProjectBackup` (L11346) и `DocumentOut.open/discard` пишут в **документ, выбранный пользователем** через SAF. Автоматической копии нет.

### 1.6 Что сверять с кодом
`docs/architecture/BONES_ARCHITECTURE.md` описывает кость как `x/y/length/angle`. В коде `Bone` хранит `hx,hy → tx,ty`, `independentRot`, `strength`, `layer`, `rotInherit`. **Расхождение: документ устарел, в качестве источника брать код.**

---

## 2. Рендер

### 2.1 Конвейер кадра: `Renderer.drawFrame` (`C/render/Renderer.cpp` L3080–3368)
1. Фон холста.
2. Обход `scene_`: `OP_LAYER`, `OP_BEGIN_GROUP`, `OP_END_GROUP` (`J/domain/render/SceneBuilder.kt` L154–156). `SceneBuilder.walk` (L612) выводит группу **один раз**, дети идут внутри неё.
3. Маски (стек `masks`, `frameMasks_`).
4. Clip-базы.
5. Вывод: на окно, в экспорт или в прокси (`proxyPool_`, `proxyGroupCache_`).
6. Сборка мусора кэшей: `gcFxCache`, `gcGroupCache`.
7. `drawSelection`.

`drawLayer` (L2604) → `drawLayerPlain` (L2855) для слоя без эффектов.

### 2.2 Групповые слои: `runGroupEffects` (L2505), `groupSubtreeRect` (L2550)
- Изолированный FBO поддерева создаётся **только** если: `opacity < 1`, режим не Normal/Pass, есть маска, или есть групповой эффект.
- `runGroupEffects` работает с **одним буфером поддерева**; копий на детей нет.
- `GroupFxBounds` — ограничивает область групповых эффектов прямоугольником поддерева (`groupSubtreeRect`).
- `keepGroupEntry` (`Renderer.h` L285) — буфер группы (или результат её эффектов) попадает в `groupCache_` (`uint64` ключ).

### 2.3 Эффекты слоя: `runEffect` (L2472), `fxContentKey` (L2706), `drawFxFromCache` (L2726)
- На каждый эффект: `acquireFbo` (L2135) + `runEffect` + композит. Освобождение: `releaseTargets` (~L2174).
- Кэш `fxCache_` (`FxEntry`, лимит 128 MB), ключ — `fxContentKey`. Инвалидация — `dropFxEntry(layerId)`.

### 2.4 Маски, блендинг, clip
- Блендинг: `SceneBuilder.blendCode` (L206–218) отображает ключ PSD в код. **Поддерживается 11 режимов** (norm, mul, scrn, over, sLit, lddg, dark, lite, div, idiv, pass). Всё остальное (Hard Light, Difference, цветовые режимы PSD) молча рисуется как Normal: `else -> BLEND_NORMAL`, комментарий «пока». Это фактическое ограничение, а не баг конкретной строки.
- Шейдер эффектов: `uMode` 0–19, 22–30 (диспетчер `kFragFx`). **Коллизия номеров:** `uMode == 20` — внутренний шейдерный режим «Tint (калька)» (`Renderer.cpp` L466), а тип эффекта 20 в `EffectMath` — это CPU-эффект Stretch Axis. Это разные пространства номеров; в шейдер эффект типа 20 не попадает. CPU-эффекты (см. §2.5) в шейдер не попадают.

### 2.5 Таблица эффектов (`Effect library`)

Источник: `J/domain/anim/EffectMath.kt`, `DEFS` (L94–~195), `EffectCategory` (L4–13). **В `DEFS` 33 эффекта в 8 категориях** (COLOR, BLUR, DISTORT, STYLE, NOISE_MOTION, CONTOUR, REPEAT, PATH_TIME). Шесть из них — CPU-трансформации (`isTransform`, L237). Остальные 27 — шейдерные. Таблица собрана скриптом по `DEFS` и `uMode` в `Renderer.cpp`, проверено по каждому.

| Категория | Код | Эффект | Исполнитель |
|---|---|---|---|
| COLOR | 0 | Chroma Key | шейдер `uMode=0` |
| COLOR | 2 | Color Correction | шейдер `uMode=2` |
| COLOR | 6 | Invert | шейдер `uMode=6` |
| BLUR | 1 | Gaussian Blur | шейдер `uMode=1` |
| BLUR | 14 | Motion Blur (24 выборки на пиксель) | шейдер `uMode=14` |
| BLUR | 15 | Zoom Blur (24 выборки) | шейдер `uMode=15` |
| DISTORT | 3 | Pixelate | шейдер `uMode=3` |
| DISTORT | 9 | Wave | шейдер `uMode=9` |
| DISTORT | 10 | Mirror | шейдер `uMode=10` |
| DISTORT | 11 | Tiles | шейдер `uMode=11` |
| DISTORT | 19 | Displacement | шейдер `uMode=19` |
| DISTORT | 20 | Stretch Axis | CPU (Kotlin, `EffectTracks.stretches`) |
| STYLE | 4 | Glow | шейдер `uMode=4` |
| STYLE | 5 | Drop Shadow | шейдер `uMode=5` |
| STYLE | 7 | Vignette | шейдер `uMode=7` |
| STYLE | 8 | Stroke | шейдер `uMode=8` |
| STYLE | 22 | Inner Glow | шейдер `uMode=22` |
| STYLE | 23 | Halftone | шейдер `uMode=23` |
| NOISE_MOTION | 12 | Noise | шейдер `uMode=12` |
| NOISE_MOTION | 13 | Shake | шейдер `uMode=13` |
| NOISE_MOTION | 16 | Spin | CPU (Kotlin) |
| NOISE_MOTION | 17 | RGB Split | шейдер `uMode=17` |
| NOISE_MOTION | 18 | Beat / Pulse | шейдер `uMode=18` |
| NOISE_MOTION | 21 | Swing | CPU (Kotlin) |
| NOISE_MOTION | 24 | Line Boil | шейдер `uMode=24` |
| CONTOUR | 26 | Drawing Progress | шейдер `uMode=26` |
| CONTOUR | 27 | Contour Gradient | шейдер `uMode=27` |
| CONTOUR | 28 | Stroke Taper | шейдер `uMode=28` |
| CONTOUR | 29 | Edge Glow | шейдер `uMode=29` |
| REPEAT | 30 | Repeat | шейдер `uMode=30` |
| PATH_TIME | 31 | Move Along Path | CPU (Kotlin) |
| PATH_TIME | 32 | Frame Echo | CPU (Kotlin): копии `Copy` в `LayerFx.kt` L406–422 |
| PATH_TIME | 33 | Time Quantization | CPU (Kotlin): `LayerFx.kt` L588 |

Правила, общие для всех:
- **«Глазок»** (`Effect.enabled`): выключенные эффекты отсекаются **до** шейдера: `EffectMath.records` (L302) фильтрует `enabled && !isTransform && def != null`; `FrameEcho`/`TimeQuant` пропускаются при отсутствии включённых. Выключенный эффект не стоит GPU-времени.
- `FxBudget.HEAVY_TYPES` (`J/domain/render/FxBudget.kt` L38) — тяжёлые эффекты для бюджета Play.
- Пересборка параметров — `EffectMath.clamp` (целые и варианты округляются, L297).

### 2.6 Камера (`Camera Layer`)
- Слой типа CAMERA **невидим** в сцене. `SceneBuilder` пропускает его (~L700) и строит вид `cameraView(effective(cam))` (L198).
- `MainViewModel.cameraIdNow()` (L2828) учитывает «глаз», клип, сцену, opacity. `cameraLayerId` L2821, `refreshCameraOverlay` ~L2844.

### 2.7 Прочее в рендере
- Текстуры: **по одной GL-текстуре на слой**, атласа нет (проверено поиском). `textures_` (`Renderer.h` L558), `evictable_`, `modifiedTex_` (не вытесняются никогда), `texUse_`.
- Бюджет текстур: 1024 MB (на Xiaomi Pad 7).
- Экспорт: `beginExport` (L962), `captureFrame` (L1096), `endExport` (L1202). См. §5.

---

## 3. Кости, меш, 2D-контроллеры, физика, `.vtelem`

### 3.1 Кости
- `Bone` (`ProjectModels.kt` L50): `hx,hy → tx,ty`, `independentRot`, `strength`, `layer`, `rotInherit`.
- `J/domain/anim/SkinMath.kt`: `MAX_INFLUENCES = 4`. Вес = `strength·len/dist`, нормировка до 1.
- Идентификаторы: `BoneIds.kt` (`BoneIds.next`, исправлен повторный выбор удалённого id в `60a312d`). `BONE_ID_BASE = 200_000`.
- Привязка: кнопка «Привязать (N)» (`ui_bind`, `res/values/strings.xml` L657) → `bindLassoToBone()` (`MainViewModel` L22385). Требует режим Bind Pose и выбранные слои.
- Автопривязка: `autoBind()` (L22722) → `autoBindNow()` (L22732).
- Hit-test кости: `hitBone` (L22141), радиус **32 px в экранных координатах**, позы из `scene?.boneDeltas` (возможен лаг до пересборки сцены).
- Запись редактирования кости: `storeBoneEdit` (L22548). При `padHoldXf` пишет в узел контроллера без ключей.

### 3.2 Mesh (сетки)
- `J/domain/anim/MeshMath.kt` (`ID_BASE = 100_000_000`, 1024 id на слой), `MeshBuild.kt`, `MeshPaint.kt` (не читался подробно), `MeshSmoothPlan.kt`.
- `MeshMath.offsets` вызывается в `tweenMeshes` (`MainViewModel` L5454).
- Предупреждение по диапазонам: Mesh (100M) и Perspective (300M) пересекаются при media-id ≈ 195 000.

### 3.3 Диапазоны id (`base` и смежные таблицы)

| Диапазон | Начало | Ёмкость / шаг | Файл |
|---|---|---|---|
| Bone | 200 000 | — | `BoneIds.kt` |
| Warp | 1 000 000 | 16 на слой | `CubicWarpGrid` |
| FrameEcho | 950 000 | — | `LayerFx.kt` |
| Mesh | 100 000 000 | 1024 на слой | `MeshMath.kt` |
| Perspective | 300 000 000 | 4 на слой | `MainViewModel.perspLayers` |
| Turb | 400 000 000 | — | — |
| Puppet | 500 000 000 | — | — |
| PathLayer | 600 000 000 | — | `PathLayerMath` |
| TextFx | 700 000 000 | — | — |
| PadXform | 820 000 000 | — | `PadXform.kt` |
| PadDef | 1 000 000 000 | SPAN 400M | `PadDeform.kt` |
| PlaybackProxy | 1 400 000 000 | — | не проверен |

### 3.4 2D-контроллеры (`_padBeta`, `ParamPad`, `PadStudio`)
- Флаг `_padBeta` (`PREF` `beta_param_pad`, **по умолчанию выключен**). Без него `padDefPendingMap` и часть путей не работают.
- `PadStudio.kt`: `keySpot` (~L85–115), `bake` (L130–214), `restore` (L218).
- `PadDeform.kt`: объект `PadDef`, `place`, `pendingId`.
- `PadKeys.kt`: `rows` (L376).
- `PadView.kt`, `PadXform.kt` (незаписанные трансформации; хранятся в `base` под `ID_BASE` 820M).
- `ParamPadOverlay.kt` (Compose): `PadArea` L537–606. **Захвата по радиусу нет**: `detectDragGestures` работает по всей площадке. «Шарик» (`m`, L598–603) — пассивный индикатор `(u,v)`, на попадание не реагирует.
- Кнопка «Готово» — в `ParamPadOverlay.kt` и `PadPhysicsDialog.kt`. Кнопки «ОК» для перспективы в коде **нет**.
- `SymbolPlayback`: режимы Hold / Loop / Once по флагам `sl` / `so`.

### 3.5 Физика (`J/domain/anim/PadPhysics.kt`, 1163 строки)
Разделы: `PhysMath` L100, `PhysCore` L330, `PadDrive` L460, `PhysEval` L534, `PhysLive` L804, `PhysFrames` L916, `PhysEdit` L953, `PhysIo` L1042. «Дыхание» — ~L67–201: синус, без шва, 4–60 циклов в минуту.

### 3.6 `.vtelem` и кости
Элемент сохраняет кости в своём `project.json` (та же модель, что у проекта). Вставка в проект — `ElementInsert.kt`; идентификаторы при вставке переназначаются (`ElementInsertPerf` — производительность вставки).

---

## 4. UI, настройки, стекло, скрытые флаги, тесты

### 4.1 Compose-слои холста
`EditorCanvas` (`MainScreen.kt` L676) накладывает ~30 слоёв-оверлеев: сетка, границы кадра, пути, кости, Warp, Mesh, пины, кисть, камера, PerfHud, ручки выделения, направляющие, курсор кисти, перспектива (`PerspOverlayLayer` L1969–1990), RasterOverlay, SelectionTransform и т. д.

Перспектива:
- `EditorShell.kt` `PerspToolRow` (L1854–1900): кнопки «Включить для группы», «Подготовить область», «Удалить область», «Наклон…», «Выпрямить», «Сбросить». **Кнопки «ОК» нет.**
- `MainViewModel`: `deformerTarget` (L11873), `warpTarget` (L11911), `ensurePersp` (L12153), `refreshPerspOverlay` (~L12177), `perspDown` (L12196, радиус 48 px, `size >= 16`).

### 4.2 Инспектор, таймлайн, свёртка папок
- `InspectorPanel.kt` L105, L113 — заготовки (TODO), вкладка эффектов пока не заполнена.
- Свёртка папок: `collapsed` (L588) → `LayerTree.flatten` (L4205) → `_rows`. **Только UI, на сцену не влияет.** `J/domain/model/LayerListView.kt`: фильтры ALL, DRAWING, TEXT, MEDIA, GROUPS, MASKS, RIG.
- Таймлайн: `J/ui/timeline/TimelinePanel.kt`; «Настройки таймлайна» (`ui_timeline_settings`, `strings.xml` L295).

### 4.3 Цикл пересборки сцены (ключевой для скорости)
- `MainViewModel.pushScene()` (L5494) — **каждый раз полная пересборка**: `buildEditorScene()` → `SceneBuilder.buildTree`. Вызывается 219 раз из разных мест.
- `transformsNow()` (L~5353–5370) собирает трансформации узлов: `base.keys`, `override.keys`, `animation.tracks.keys`, `clips`, `fxLayers`, `hiddenIds()`, `ghosts`. Фильтр `SceneHotPath.isNodeId` (`J/domain/render/`).
- Во время Play кэш `playScenes` (по номеру кадра) отдаёт готовую сцену. `setFrame` (L23899) выставляет `pushForFrame = true`.
- Play: Choreographer-callback (L24267 → ~L24225) → `setFrame` → `pushScene`.

### 4.4 Настройки и стекло
- `AppSettings` (`SharedPreferences` `vt_app`, `vt_colors`): 56 `PREF`-констант.
- `SettingsDialog.kt`: `TABS` (L122), 39 переключателей. Подпись «В разработке» ставится по набору `available` (L239) — по имени переключателя она почти не срабатывает. **Работоспособность не проверена.**
- Стекло: `Glass.kt` (`GLASS_ALPHA = 0.92`, `GLASS_DIM = 0.28`, радиус 8–120 px, `FLAG_BLUR_BEHIND` с API 31).
- `GlassSurfacePolicy.kt`: пресеты DIALOG / BOTTOM_INSPECTOR / SIDE_PANEL / FLOATING_PANEL; авто-отключение при `THERMAL`, `POWER_SAVE`, `LOW_TIER`, `SLOW_FRAMES`.
- `ui/shell/GlassRuntime.kt`: `GlassRuntime` и `GlassAutoMonitor`.

### 4.5 Скрытые флаги и тесты-проверяльщики
- Скрытые флаги: `PREF`-ключи, которые в UI не видны или включаются отдельно. Примеры: `beta_param_pad` (`_padBeta`, по умолчанию выкл.), `auto_keyframes` (читается через `appPrefs()`). Поля `AppSettings` (`touchDetection`, `longPressPicker`, `longPressPickerStylus`, `cursorHoverPreview`, `palmContactFilter`, `showGrid`) — это не `PREF`-ключи, а свойства настроек, читаемые из `LocalAppSettings`.
- Тесты-проверяльщики: из 177 тестов, читающих исходники строками (`readText` по `src/main`), самые объёмные — `I18nThemeTest`, `Sprint40WiringTest`, `Release0839Test`, `Sprint39WiringTest`, `Sprint66WiringTest`. **Они проверяют наличие строки в тексте, а не поведение.** Компиляция и поведение проверяются только в CI.
- Поведенческие тесты — в `T/…/*Test.kt` с обычными вызовами (например, `ExportMathTest`, `VideoExportPolicyTest`, `GroupTimelineTest`).

### 4.6 I18n
- `T/com/vibetoon/I18nCoverageTest.kt`: `entries()` (L23), `everyRussianLiteralInAppCodeIsTranslated` (L173). **Любой русский литерал в коде (включая `Log.*`) должен быть переведён или добавлен в `tools/i18n/pairs*.py`, после чего запускается `gen.py`.** Этот тест сейчас падает на `9d06ae8`.
- Артефакты: `res/values*/strings.xml`, `J/ui/i18n/I18nTable.kt`.

---

## 5. Кисти, ввод, экспорт

### 5.1 Ввод (стилус и касание)
Путь события: `MainScreen.EditorCanvas` →
1. `.motionEventSpy` → `StylusTracker.onEvent` (исторические точки нажима, наклон, `TOOL_TYPE_ERASER`, `getHistoricalPressure`). Для пера — `StylusLatency.wantsUnbuffered` → `hostView.requestUnbufferedDispatch(it)` (MainScreen L722).
2. `.pointerInput(hoverEnabled)` — hover (`paintHover`) в фазе `Initial`.
3. `.pointerInput(Unit)` — контакт пера: `touchFilter.observePen`, `vm.paintStylus(pressed)` (защита от ладони).
4. `.pointerInput(longPress…)` — пипетка удержанием (`LongPressPicker.pointerAllows`, `touchFilter.blockTouch`).

Все обработчики наблюдают `Initial` и ничего не потребляют, кроме явных случаев.

Палец и перо: `StylusTouchFilter` (`J/domain/input/`), `palmContactFilter` (`TouchPaintPolicy.palmContact`).

Hit-test и координаты:
- Холст: экранные координаты, пересчёт в координаты сцены через `vm.onViewSize`.
- Кость: `hitBone` (L22141) — 32 px экранных.
- Контроллер: `PadArea` (см. §3.4) — без радиуса.

### 5.2 Кисти и растр
- `J/domain/paint/` (43 файла), `J/domain/raster/` (43 файла).
- Нативно: `Paint.cpp` (`kDabVert`, `kDabFrag`, `paintBegin`, `paintDabs`, `paintEnd`, `paintEndAsync`, `paintPoll`, `paintRestore`). Штрих создаёт `PaintOp` с пикселями «до»/«после» для undo.
- `MainViewModel.Snapshot` (L446): поля `paintOp`, `textureOp` (`ExpandedLayerHistory`), `meshCells`, `drafts` — все входят в undo.
- Не читались подробно: кисти внутри `MeshPaint`, `PlaybackProxy`.

### 5.3 Экспорт

**Видео (MP4 / H.264, HEVC):**
- `J/render/VideoExporter.kt`: `ExportSpec` (L22), `createWindowSurface` (~L145), `videoFormat` (L136), `SurfaceSink` (L163), `YuvSink` (L261), `Drain` (L343).
- `J/render/Mp4ExportJob.kt`: `step` (L35) → sink.
- `J/render/VtGLSurfaceView.kt`: `ExportConfigChooser`, `init` (L647), `startExport` (L323), `exportStep` (L335), `exportVideo` (L1083), `exportTask` (L1134).
- `J/domain/export/VideoExportPolicy.kt`: `bitrate` (L57) = `w·h·fps·0.25`, для HEVC ×0.6; `plan` (L69): выбор кодека и размера; `avcLevel` (L112).
- `J/render/VideoCodecs.kt`: `maxBitrate` (L31) — максимум по энкодерам.
- `J/domain/export/ExportMath.kt`: `size` (L23), `videoSize` (L32).
- Формат MediaFormat (`videoFormat`): `KEY_BIT_RATE`, `KEY_FRAME_RATE`, `KEY_I_FRAME_INTERVAL = 1`, `KEY_COLOR_FORMAT`, `KEY_PROFILE` (High / Main HEVC). **`KEY_BITRATE_MODE` не задаётся** — используется режим энкодера по умолчанию. (Только читается в `logEncoder`, L128.)

**Другие форматы** (`MainViewModel`):
- Неподвижный кадр: `exportStill` (L11013).
- GIF: `exportGif` (L11054) → `GifEncoder` (`J/domain/export/GifEncoder.kt`, LZW, локальная палитра).
- PNG-архив: `exportPngZip` (L11097).
- MOV с альфой: `exportMov` (L11148) → `MovWriter.kt` (PNG-кадры, PCM-звук, без системных кодеков).
- PSD: `exportPsd` (L11220) → `PsdWriter.kt`.
- Только звук: `exportAudioOnly` (L11312).
- Резервная копия проекта: `exportProjectBackup` (L11346).
- Кисти: `exportBrushesTo` (L13276), `exportBrushPackageTo` (L13640).

**Фоновая работа:** `J/work/BackgroundWorkService.kt` — foreground-сервис (`FOREGROUND_SERVICE_TYPE_DATA_SYNC` с API 29).

**Нативная часть экспорта:** `Renderer.beginExport` (L962), `captureFrame` (L1096), `endExport` (L1202); `captureToTexture`, `readPixel`. Внутри `captureFrame` забирает `fboPool_`, `groupCache_`, `fxCache_`. В `9d06ae8` добавлен кэш `snapPool_` / `snapBackdropTex_` / `readTex_` (см. §5.4).

### 5.4 Известные факты по экспорту (наблюдения, не замеры)
- Ошибка `EGL config is not recordable` при Surface-экспорте: `createWindowSurface` берёт конфиг по `EGL_CONFIG_ID` контекста и требует `EGL_RECORDABLE_ANDROID == 1`; `init` задаёт только `setEGLContextClientVersion(3)`. Причину подтверждает текст ошибки; наличие recordable-бита на устройстве не замерено.
- Экспорт падает в readback-fallback; разница 720p/1080p почти не видна. Возможные причины (не подтверждены): отсутствие `KEY_BITRATE_MODE`, цветовой формат/стандарт (readback BT.601, Surface — другой), даунскейл фильтрацией.
- Размеры: `ExportMath.videoSize` раньше резал до кратности 16 (1080 → 1072). Исправлено в `9354b2e`/`9d06ae8`: `videoSize = size`.

---

## 6. Узкие места для 60+ слоёв (по коду)

Оценки ниже выведены из кода, **на устройстве не замерены**.

1. **Полная пересборка сцены на каждое изменение.** `pushScene()` (L5494) вызывает `buildEditorScene()` → `SceneBuilder.buildTree` по всему дереву; `transformsNow()` проходит по `base.keys`, `override.keys`, `tracks.keys` и `clips`. Сложность — O(все узлы) на каждый `setFrame` и каждую правку. Во время Play смягчает только кэш `playScenes` по кадру. *Где смотреть:* `MainViewModel` L5353–5370, L5494, L23899.

2. **Одна GL-текстура на слой, без атласа.** `textures_` (`Renderer.h` L558) и бюджет 1024 MB. При 60+ растровых слоях число текстур, загрузок `UploadQueue` и вытеснений растёт линейно; `modifiedTex_` не вытесняется никогда, поэтому редактирование многих слоёв быстро упирается в бюджет. *Где смотреть:* `Renderer.h` L558–565, `UploadQueue.cpp`.

3. **Стоимость на слой: отдельный проход эффектов и FBO.** `drawLayer` делает `acquireFbo` + `runEffect` + композит на каждый эффект (`Renderer.cpp` L2604, L2472). Motion Blur и Zoom Blur — по 24 выборки на пиксель (шейдер `uMode` 14, 15). Кэш `fxCache_` (128 MB) и `fxContentKey` (L2706) спасают только при неизменном содержимом. *Где смотреть:* `Renderer.cpp` L2472–2726, `EffectMath.records` L302.

4. **Undo — полные снимки.** `checkpoint` (L6018) вызывает `snapshot()` (L5999): копируется `HashMap(base)`, `media.toList()`, `_clips`, `_bones`, `meshes` и т. д. Стек до 50 записей, троттлинг 700 мс. При большом `base` каждая правка — O(N) памяти и копирования. *Где смотреть:* `MainViewModel.kt` L446–470, L5999–6030.

5. **Блендинг и пересчёт групп на каждый кадр.** Из 11 поддерживаемых режимов `blendCode` (`SceneBuilder.kt` L206–218) остальные рисуются как Normal. Групповые слои с opacity/режимом получают изолированный FBO (`Renderer.cpp`, `groupCache_`, `groupOcc_`). При 60+ слоях в группах пересчёт поддерева выполняется в каждом кадре, пока не сработал кэш `groupCache_`. *Где смотреть:* `SceneBuilder.kt` L206–218, `Renderer.cpp` L2505–2550.

Дополнительно (меньший приоритет): `LayerTree.flatten` (`MainViewModel` L4205) при каждом изменении списка; `cellGapIds(_frame.value)` в `transformsNow()` — пересчёт на каждом кадре; `ElementStore.list()` сбрасывает кэш при изменении штампа каталога.

---

## 7. Что не проверено и открытые вопросы

- `MeshPaint.kt`, `PlaybackProxy` (диапазон 1.4e9) — читались поверхностно.
- Тесты-проверяльщики по группам — перечислены, но построчно не разбирались.
- Поведение «ОК» для перспективы и «шарика» контроллера — по коду не воспроизводится; в UI «ОК» нет, решение: фиксация через `ADD KEY` (`ParamPadOverlay.kt` L394).
- Работоспособность переключателей «В разработке» (`SettingsDialog.kt`) не проверена.
- Экспорт на Xiaomi Pad 7 и Huawei Nova 10 SE — наблюдения из логов, без замеров recordable-конфига и скорости по размерам.
- Для Huawei Nova 10 SE в коде нет отдельных веток (поиск по `huawei` в `app/src/main` и `docs` пуст).
