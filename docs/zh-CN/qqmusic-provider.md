# QQ 音乐提供器

本文说明当前原生 Android 客户端的接入结构、功能边界与维护入口。工程构建与发布流程见[开发指南](../development.md)，共享 Rust 层的精确版本以 [Cargo manifest](https://github.com/YAQMC/YAQMC/blob/main/crates/yaqmc-provider-qqmusic/Cargo.toml) 和 [Cargo.lock](../../Cargo.lock) 为准。当前 `0.2.1` 锁定的依赖为：

- YAQMC Core / Provider：`91cbe3e0fa2b8cd2b6024f1f5a5d4f357c5ef7e1`
- `qm-api-rs`（`qqmusic-api`）：`2ebb8d6324e72a3130890831fa0d6b6c750a89fe`

依赖版本变化时同步核对本页、构建配置和来源记录，不将历史研究中的固定提交当作当前依赖。

## 实现结构

| 层次         | 职责与入口                                                                                                                                                                                                                                    |
| ------------ | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Android 界面 | `NativeViewModel`、`NativeCatalogRepository` 与 Compose 页面协调首页、发现、搜索、详情、音乐库、播放器、歌词、评论、统计和设置                                                                                                                |
| Android 宿主 | [CoreManager](../../apps/android/nativeApp/src/main/java/org/yaqmc/android/core/CoreManager.kt) 管理 Core 与凭据回调；[CredentialStore](../../apps/android/nativeApp/src/main/java/org/yaqmc/android/core/CredentialStore.kt) 与 [CredentialVault](../../apps/android/nativeApp/src/main/java/org/yaqmc/android/core/CredentialVault.kt) 加密保存凭据 |
| 登录页面     | [OAuthActivity](../../apps/android/nativeApp/src/main/java/org/yaqmc/android/OAuthActivity.kt) 与 [PhoneSecurityVerificationActivity](../../apps/android/nativeApp/src/main/java/org/yaqmc/android/PhoneSecurityVerificationActivity.kt) 分别承接隔离的 OAuth 网页和手机号安全验证 |
| 媒体与系统   | [PlaybackService](../../apps/android/nativeApp/src/main/java/org/yaqmc/android/media/PlaybackService.kt)、Media3 与音频焦点策略维护后台播放、系统媒体控制和通知                                                                                   |
| JNI 与 Core  | [yaqmc-android](../../crates/yaqmc-android/src/lib.rs) 桥接调用；Rust Core 管理实际播放、队列、推荐会话、播放状态与持久化                                                                                                                      |
| 提供器接口   | [yaqmc-provider-api](https://github.com/YAQMC/YAQMC/blob/main/crates/yaqmc-provider-api/src/lib.rs) 定义账号、目录、音源、歌词与统计等边界                                                                                                     |
| QQ 音乐实现  | [qqmusic.rs](https://github.com/YAQMC/YAQMC/blob/main/crates/yaqmc-provider-qqmusic/src/qqmusic.rs) 协调提供器业务；`qm-api-rs` 承担目录、搜索、音源、歌词、评论和部分账号接口 |
| 歌词渲染     | 当前歌词由 `dev.yaqmc:amll-android` 渲染，布局与预设由 Compose 管理；[LyriconOutput](../../apps/android/nativeApp/src/main/java/org/yaqmc/android/media/LyriconOutput.kt) 提供状态栏歌词输出 |

目录搜索与详情、清晰音源、歌词获取与解密、QMC 解密、部分凭据和原始账号写入由固定依赖承担；YAQMC 保留登录编排、权益与音源选择、加密音源请求、写入结果协调、缓存、评论与播放统计映射以及页面状态。具体分工随实际源码维护。

## 账号与授权

Android 提供 QQ 音乐扫码登录、手机号登录（含验证码与安全验证），以及 QQ / 微信授权登录。OAuth 使用无 JavaScript 桥接、无文件或内容访问、无持久浏览器状态的隔离 Android `WebView`；手机号安全验证使用独立页面，仅保留验证完成所需的页面桥接并在退出后清理缓存与 Cookie。回调地址、外部跳转和目标包均按授权规则校验。当前宿主不再使用 Electron `BrowserWindow`。

凭据通过 [CredentialStore](../../apps/android/nativeApp/src/main/java/org/yaqmc/android/core/CredentialStore.kt) 与 [CredentialVault](../../apps/android/nativeApp/src/main/java/org/yaqmc/android/core/CredentialVault.kt) 加密保存，Rust 提供器管理会话恢复、续期和请求作用域。账号更换或退出时使旧账号请求和缓存结果失效；界面使用账号信息投影。新增账号链路时核对登录成功、拒绝、取消、超时、重新授权、冷启动恢复和续期失败等状态。

## 目录、播放与交互

- **目录与搜索**：首页推荐、发现、搜索及歌曲、歌手、专辑、歌单、播客与 MV 详情均通过规范模型传递。音源、目录和账号权限分别处理，不能把可展示条目等同于可播放音源。
- **音质与缓存**：音质候选按账号权益和实际返回结果解析，播放器显示实际音质。加密音源密钥用于原生解码路径，媒体缓存保存密文；请求、解密和可用性选择入口见共享仓库中的 [qqmusic.rs](https://github.com/YAQMC/YAQMC/blob/main/crates/yaqmc-provider-qqmusic/src/qqmusic.rs)、[QMC 适配](https://github.com/YAQMC/YAQMC/blob/main/crates/yaqmc-provider-qqmusic/src/qmapi/qmc.rs)和[歌词适配](https://github.com/YAQMC/YAQMC/blob/main/crates/yaqmc-provider-qqmusic/src/qmapi/lyric.rs)。
- **歌词**：规范化后提供逐行、逐字时间和翻译 / 罗马音。歌词偏移、定位、布局预设和跟随行为由相关模型与 Compose 实现共同检查；状态栏歌词仅在用户开启后向 Lyricon 输出。
- **评论与统计**：评论支持热门 / 最新排序、发送、回复、点赞、手动加载更多回复、头像和 IP 属地；本地收听统计与官方统计分开处理，播放状态上报默认由用户控制。
- **跨设备续播（实验性）**：可读取近期设备播放快照并尝试接管，默认关闭状态上报。该能力依赖官方服务当前返回和账号状态，界面结果不能证明另一台设备一定已暂停，见 `NativeDevicePlayback.kt` 与对应提供器接口。

## 缓存与接口变化

元数据、实体、歌词、封面、音频和账号数据使用不同缓存规则，时限与键版本见源码。账号数据按会话隔离，认证错误按实际结果反馈。

上游响应变化时修改提供器边界、解析器和脱敏样本，保留明确的失败与重试行为；规范化接口变化同时核对协议样本、JNI 和 Kotlin 调用。确定性测试使用脱敏样本，真实服务及设备操作的覆盖范围分别记录，检查入口统一使用开发指南。

## 历史研究与来源

[历史协议研究账本](../qqmusic-provider.md)保留 2026-08 的端点观察、请求字段、固定提交和研究来源；[Windows 官方客户端互操作记录](qqmusic-official-interoperability.md)保留当时桌面版本的观察。两者按各自日期和平台使用，当前 Android 行为从上述实现入口核对。

实际复用的来源与许可见[第三方声明](../../THIRD_PARTY_NOTICES.md)、[qm-api-rs 来源记录](../release/qm-api-rs-provenance.md)和[来源台账说明](../release/provenance.md)，致谢见[鸣谢](../../ACKNOWLEDGEMENTS.md)。
