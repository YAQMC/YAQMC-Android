# Third-party notices

## 当前原生 Android 版本

当前应用使用 Kotlin / Compose 原生界面与 Rust Core。各版本的对应源码资料维护实际依赖清单、精确版本、来源、适用许可证和保留的声明，见[对应源码交付政策](CORRESPONDING_SOURCE_POLICY.md)。历史 Web / 桌面组件的声明在下文保留，不表示它们仍包含在当前 APK 中。

- Rust 依赖以发布提交的 `Cargo.lock` 为准，随源码保留各包的许可证和版权声明。当前原生 Android 的 `Cargo.lock` 固定 `qqmusic-api` 为 `qm-api-rs` 提交 `840d584f085b65e67a4d919eeb8dc26add149254`，并固定共享 `YAQMC` 层为 `b214fc48c437bf458d0b09a168788d5bd438d287`。
- Android 运行时的 AndroidX、Jetpack Compose、Media3 / ExoPlayer、Kotlin、协程、Coil、OkHttp、Guava 及 JetBrains 注解依赖采用 Apache-2.0；精确坐标、POM（含父 POM）、源码和适用声明随依赖清单交付。
- `com.materialkolor:material-color-utilities:4.0.5` 用于莫奈动态取色，采用 MIT 许可证；来源与精确依赖随源码清单保留。
- `io.github.proify.lyricon:provider:0.1.85` 用于状态栏歌词，来源于 [Lyricon API](https://github.com/tomakino/lyricon-api)，采用 Apache-2.0 许可证；状态栏歌词默认关闭。
- `dev.yaqmc:amll-android` 用于原生歌词渲染，采用 AGPL-3.0-only；[许可证正文](apps/android/nativeApp/src/main/assets/licenses/amll-AGPL-3.0.txt)随 APK 保留，CI 通过固定提交构建该依赖。
- 应用内的按钮与播放控制等图标（`NativeIcons.kt` 及 `ic_oauth_*.xml`）来自 [Material Symbols Rounded](https://fonts.google.com/icons)，Copyright Google LLC，采用 Apache-2.0；仅将官方 24px SVG 路径转换为 Compose ImageVector / Android VectorDrawable，[许可证正文](apps/android/nativeApp/src/main/assets/licenses/material-symbols-Apache-2.0.txt)随 APK 保留。
- `androidx.graphics:graphics-path:1.0.1` 包含 C++ / JNI 实现，除 sources JAR 外，源码附件另保留[官方发布记录](https://developer.android.com/jetpack/androidx/releases/graphics#graphics-path-1.0.1)所指提交 `8a05a22af450d589ef911d772a001a49dcb05b71` 的完整模块源码，适用 Apache-2.0。
- `rustls:rustls-platform-verifier:0.1.1` 的 AAR 随 `rustls-platform-verifier-android` crate 提供，适用 MIT 或 Apache-2.0。源码附件另包含[上游 0.1.1 版本提交](https://github.com/rustls/rustls-platform-verifier/commit/da3d9c36f48fb9f8f97e94f132fdab67ab0fc75b)中的 Android 工程及两份许可证正文。
- Guava 的 `listenablefuture:9999.0-empty-to-avoid-conflict-with-guava` 是不含类文件的冲突占位 JAR；保留其空归档、POM 与父 POM 许可说明。

YAQMC's production QMC/mflac decryptor delegates to the pinned `qm-api-rs`
revision `840d584f085b65e67a4d919eeb8dc26add149254`, which independently
adapts cipher behavior from the MIT-licensed project below. Upstream files were
not vendored. Protocol-only research references, including GPL/LGPL and
unlicensed repositories, are recorded in
[docs/qqmusic-provider.md](docs/qqmusic-provider.md) and are not reproduced
here.

## Apple Music-like Lyrics（历史插件歌词场景）

Source: <https://github.com/amll-dev/applemusic-like-lyrics>

Packages: `@applemusic-like-lyrics/core` / `react` `0.5.2`。旧版 Android 插件场景曾复用 YAQMC 上游的 React 场景与原版 AMLL 歌词播放器；当前构建已移除该插件运行时和对应 npm 依赖，普通歌词页由原生 Compose 与 `amll-android` 实现。

License: GNU Affero General Public License version 3 only (`AGPL-3.0-only`). These official packages were used by historical desktop and Android plugin renderers without local modification. Current native lyrics use the separately pinned `amll-android` dependency; its [license notice](apps/android/nativeApp/src/main/assets/licenses/amll-AGPL-3.0.txt) remains in the APK, and distributors must continue to satisfy the applicable GPLv3/AGPLv3 obligations for both the historical packages and the native lyrics dependency.

`mzj3920/qqmusic-decrypt`, AynaLivePlayer/miaosic, and official QQ Music Electron ASAR contents are **not**
in-tree YAQMC sources. The `mzj3920` and ASAR claims were removed from the current pinned `qm-api-rs` revision;
miaosic was protocol corroboration only.

## YAQMC 共享插件宿主与前端（历史）

旧版 Android 插件入口、WebView 场景、共享前端源码及其打包产物已从本仓库移除。共享 Rust Core 仍保留上游 [YAQMC/YAQMC](https://github.com/YAQMC/YAQMC/tree/e6136cf5b03f1417b33fdc3c1add292c2c855368) 的插件实现供后续重构参考，适用 GPL-3.0-or-later；当前 Android 构建未启用 `plugins` feature，不打包 WebAssembly 插件宿主或浏览器资源。

## Rust Provider Component examples（历史插件示例）

The optional, unsigned API v3 example packages formerly under `examples/plugins/packages/` contain WebAssembly Components
built from the checked-in Rust sources and lockfiles. They are not built into the YAQMC desktop executable. The
complete platform example directly uses:

| Package       | Version   | Upstream                                          | License declared by the crate                      |
| ------------- | --------- | ------------------------------------------------- | -------------------------------------------------- |
| `dlmalloc`    | `0.2.11`  | <https://github.com/alexcrichton/dlmalloc-rs>     | MIT or Apache-2.0                                  |
| `serde_json`  | `1.0.145` | <https://github.com/serde-rs/json>                | MIT or Apache-2.0                                  |
| `wit-bindgen` | `0.46.0`  | <https://github.com/bytecodealliance/wit-bindgen> | Apache-2.0 with LLVM exception, Apache-2.0, or MIT |

The example `Cargo.lock` files are the authoritative transitive resolutions. Source distributions retain those
lockfiles and the project GPL notice; distributors should preserve the upstream license choices applicable to the
exact resolved crates.

## QMCDecode

Source: <https://github.com/gongjiehong/QMCDecode>
Revision: `aea76301a08678100ec677cb61a8458bc75662ec`

| Upstream file / range                                           | Pinned `qm-api-rs` target                                           | Transformation                                                                                                                              |
| --------------------------------------------------------------- | ------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------- |
| `QMCDecode/QMCipher.swift` `QMMapCipher.getMask` / `rotate`     | `src/qmc.rs` `Qmc2Map::decrypt_in_place`                            | Independent Rust rewrite of the non-circular `(key << rot) \| (key >> rot)` mask. The key is indexed with `key.len()` rather than `& 0xFF`. |
| `QMCDecode/QMCipher.swift` `QMRC4Cipher`                        | `src/qmc.rs` `Qmc2Rc4` / `decrypt_in_place`                         | Independent Rust rewrite of the 128-byte first segment and 5,120-byte segmented RC4 stream.                                                 |
| `QMCDecode/QMCKeyDecoder.swift` and `QMCDecode/TeaCipher.swift` | `src/qmc.rs` `derive_key`, `simple_make_key`, `decrypt_tencent_tea` | Independent Rust rewrite of ekey TEA unwrapping after any EncV2 outer wrapper is removed.                                                   |

The YAQMC file `YAQMC/crates/yaqmc-provider-qqmusic/src/qmc.rs` now only validates
and redacts the media key before selecting
`YAQMC/crates/yaqmc-provider-qqmusic/src/qmapi/qmc.rs`'s `QmapiQmcDecryptor`. That
adapter delegates Map, segmented-RC4, and ekey processing to the pinned symbols
above; the former duplicate in-tree cipher and TEA implementation was retired
when the production provider cut over to the pinned dependency.

MIT License

Copyright (c) 2019 程序猿老龚 gjh.me

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
