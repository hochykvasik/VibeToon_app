# Block 3 audit, pass 2/3

This map records the hot paths inspected before the optimization patch. It is intentionally
implementation-oriented so a later pass can compare measurements on real devices.

| Area | Current path | Bottleneck and risk | Decision in this pass |
|---|---|---|---|
| Export | `domain/export/VideoExportPolicy.kt`, `render/VideoExporter.kt`, `data/ExportVideoFrames.kt`, `domain/export/GifEncoder` | 4K multiplies pixels, readback and encoder bandwidth. HEVC/H.264 support and bitrate caps vary by device. GIF is palette/CPU-bound and has no alpha parity with PNG/MOV. A forced size or codec change can alter output dimensions. | Keep the existing ladder and codec fallback. Treat `VideoPlan.notes` as the compatibility contract. No silent format conversion. |
| Cel/effects | `MainViewModel.sceneRoots/celCopiesNow/syncCelLayers`, `CelStack.compositeKey`, `SceneBuilder.buildTree`, `Renderer.cpp` effect passes | Re-uploading frame layers or rebuilding effects during a drag causes jank. Cel composite key excludes live rig motion by design. Old `ls` and one-layer cells remain the fallback. | Preserve the key `(trackId, frameId, celStackHash, renderScale)` and the existing texture budget. Verify this key in regression tests before changing native render passes. |
| Timeline/scrub | `MainViewModel.setFrame/scrubTo`, `CellFrameCache`, `OnionTaskGate`, `ScrubPreview`, `PlaySceneCache` | Decode, onion uploads, audio and scene publication can be requested faster than the UI can consume them. Stale onion work is cancelled, while audio needed a small coalescing guard. | Added `ScrubRequestCoalescer`. Visual frame changes stay immediate. Auxiliary scrub audio is limited to one newest request per 45 ms. |
| Groups/camera | `SceneBuilder.cameraView/buildTree`, `GroupEffects`, `Renderer.cpp` scissor/crop paths | Group FX and camera post effects can expand FBO work and must keep preview/export parity. Crop mistakes can expose pixels outside the canvas. | Keep SceneBuilder ordering and scissor/crop policy unchanged. Camera precipitation remains a separately tracked native-stage risk. |
| Rig/deformation | `PadPhysics.kt`, `BonePerspective.kt`, `MeshBuild.kt`, `SceneBuilder.skinnedOffsets`, JNI render buffers | Physics, controllers, meshes, pins and dirty flags share large arrays. IDs around 1.9B–2.05B must not collide with media, bones or mesh vertices. | Keep allocator ranges and deterministic physics limits. No data-format rewrite in this pass. |
| Kotlin/C++ memory | `BudgetLru`, `CellFrameCache`, `TextureBudget`, `TextureMemoryHost`, `Renderer.cpp` FBO/texture pools | VRAM spikes come from full-resolution decode, FBO ping-pong and long-lived overlays. A global pool change can cause visual corruption. | Retain byte-budget LRU and generation cancellation. Measure native FBO reuse on target devices before changing ownership. |

## Open risks carried forward

- Cross-device and cross-version `.tsproj` backups still need device round-trip fixtures.
- Duplicate-frame remapping must be checked with a full archive, including `ls` and `cls` files.
- `tools/i18n/check_pairs.py` reports 56 historical duplicate keys. They are pre-existing and were not silently rewritten.
- Precipitation (`uMode == 34`) still needs a dedicated preview/export tail audit when the camera post-stage is changed.

## Compatibility invariants

`versionName` remains `0.8.40`, `versionCode` remains `120`, and `applicationId` remains
`com.vibetoon`. Old cells without `ls` and old projects without `cls` continue to resolve to
the base layer.
