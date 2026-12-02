# 能力驱动的播放策略与兼容性诊断

- 日期：2026-12-02
- 状态：第一版已实现，持续迭代
- 背景：Windows PC 服务端 + Android TV/Media3 客户端

## 实施进度（2026-12-02）

第一版已经完成：

- TV 在连接后分析并上传带 revision 的能力快照。
- PC 按设备持久化能力，播放请求通过 revision 使用已保存快照。
- 自动策略使用容器、视频/音频 MIME 和最大分辨率选择播放方式。
- 新增 `transcodeAudio`，可以复制兼容的视频并把音频转为 AAC stereo。
- 完整转码同样强制 AAC stereo，修复多声道 AAC 写入 ADTS 失败。
- Direct 返回真实容器 MIME，播放计划向 Media3 显式传递 MIME 和选择原因。

尚未完成：

- 源媒体 profile、level、bit depth、HDR 和帧率的精确探测与匹配。
- 兼容性 observation、失败阈值、临时 blacklist 和自动恢复。
- PC 端诊断样本与手动“兼容性诊断”入口。
- 仅视频转码和字幕动作的独立计划表达。

## 背景与问题

当前自动策略把 MP4 + H.264 + AAC 视为 Direct，把非 MP4 的 H.264 + AAC 视为 Remux，其余情况统一 Transcode。虽然 TV 已上传解码器 MIME 列表，但服务端尚未真正使用这些能力。

实机验证表明，某些 HEVC/H.265 资源在自动模式下被 PC 强制转码后播放失败，而强制 Direct 时 TV 可以正常播放。这说明终端的实际能力明显强于当前静态规则，PC 不应仅因为视频不是 H.264 就进行完整视频转码。

Windows FFmpeg 日志中的直接失败原因为：

```text
[adts] channelConfiguration > 7 is not supported in ADTS
Could not write header
```

这表示 HLS/MPEG-TS 输出中的 AAC 多声道配置无法写入 ADTS，而不是 HEVC 解码或 x264 初始化失败。兼容性 fallback 应显式把音频转换为 AAC 立体声，而不是无条件保留源声道数。

## 已确定决策

### 1. 使用能力驱动的播放规划

整体模型定义为：**终端分析能力、PC 保存能力、服务端生成计划、终端反馈结果、系统持续校正**。

TV 不单独决定 PC 是否转码。TV 掌握本机解码器、显示和音频输出能力；PC 掌握源媒体属性、FFmpeg 能力、当前资源占用和服务端策略。因此最终播放计划由 PC 根据双方信息生成。

PC 视频转码保留为必要的 fallback，但不再作为所有非 H.264 视频的默认路径。

### 2. 首次连接上传能力快照

TV 首次连接或能力指纹变化时分析终端能力，并将快照上传给 PC。PC 按已授权设备保存能力，后续播放解析通过设备身份读取快照，不要求每次请求重复发送完整能力列表。

能力快照不是永久事实。以下情况需要重新分析或上传：

- TV 应用或 Media3 版本变化。
- Android 系统版本变化。
- 解码器列表或能力指纹变化。
- 显示设备、分辨率或 HDR 状态变化。
- HDMI/音频输出路径变化。
- 能力协议 schema 升级。
- 快照超过约定有效期。

平常播放请求可以携带轻量的 `capabilityRevision`。PC 缺少对应 revision 或快照已经过期时，再要求 TV 上传新快照。

### 3. 能力分析范围

首版能力模型至少覆盖：

- 终端信息：设备型号、Android 版本、应用版本、Media3 版本。
- 传输和封装：HTTP Range、HLS、MPEG-TS、fMP4 HLS、MP4、Matroska、WebM。
- 视频：MIME、profile、level、最大分辨率/帧率、8/10-bit、HDR 类型、是否硬件加速。
- 音频：MIME、最大声道数、采样率、是否支持 passthrough、当前音频输出路径。
- 字幕：SRT、WebVTT、ASS/SSA、PGS 等支持情况，为后续字幕策略预留。

PC 的媒体探测需要相应补充 profile、level、pixel format、bit depth、帧率、HDR、声道数、channel layout 和采样率。只有终端能力和源媒体属性使用同一组特征，才能可靠匹配。

### 4. 播放计划按轨道拆分

长期模型不应只有 Direct、Remux、Transcode 三个互斥枚举，而应表达每一层的处理动作，例如：

```text
delivery: direct | hls
containerAction: keep | remux
videoAction: copy | transcodeH264
audioAction: copy | transcodeAacStereo
subtitleAction: direct | convert | burnIn
reasonCodes: [...]
fallbackPlans: [...]
```

初始决策顺序：

1. 容器、视频、音频均兼容：Direct。
2. 编解码器兼容但容器不兼容：Remux。
3. 视频兼容但音频不兼容：复制视频，只把音频转为 AAC 立体声。
4. 音频兼容但视频不兼容：只转视频，必要时规范化音频。
5. 位深、HDR、profile、level、分辨率或帧率不兼容：完整转码。
6. 实际播放失败：根据失败阶段使用下一条 fallback plan。

### 5. 声明能力和实际兼容性分开保存

Android 解码器声明可能不准确，因此不能把 `MediaCodecList` 的结果直接视为已验证能力。PC 需要分别保存：

- `DeviceCapabilitySnapshot`：TV 声明的静态和动态能力。
- `CompatibilityObservation`：真实播放或诊断得到的成功、失败和失败阶段。

观测记录应至少以以下维度限定作用域：

```text
设备能力指纹
播放器/应用版本
容器
视频 codec + profile + level + bit depth + HDR + 尺寸/帧率档位
音频 codec + profile + channel layout
失败分类
```

禁止因单个特殊文件失败而 blacklist 某台设备的全部 HEVC、AAC 或整个容器类型。

## Blacklist 初始方案

Blacklist 实际上是带作用域、可恢复的兼容性覆盖规则，不应是永久封禁。初始阈值方案如下：

1. 第 1 次符合条件的失败：仅记录，不改变全局能力判断；当前播放允许立即使用 fallback。
2. 同一兼容性签名连续第 2 次失败：标记为 `suspect`，后续相同组合优先尝试更安全的计划。
3. 同一设备指纹、兼容性签名和失败分类在 7 天内出现 3 次独立播放失败：建立临时 blacklist。
4. 临时 blacklist 默认有效期 30 天，到期后允许重新试探。
5. 同一签名成功完整播放一次后，清除连续失败计数和 `suspect` 状态；成功记录可以解除临时 blacklist。
6. TV 应用、Android 系统、解码器、显示或音频路径指纹变化后，旧 blacklist 不直接继承，需要重新验证。

只有确定属于终端兼容性的失败才计数，例如：

- 容器解析不支持。
- 视频或音频 decoder init 失败。
- 稳定复现的 decoder runtime 失败。

以下失败不得计入 blacklist：

- 网络中断、超时或 Wi-Fi 切换。
- 401/403 等鉴权问题。
- 源文件不存在或读取失败。
- PC FFmpeg 启动、转码或封装失败。
- 用户主动停止播放。
- 无法归类的单次异常。

阈值、观察窗口和 TTL 应作为服务端配置或常量集中管理，后续通过真实设备数据调整。

## 手动兼容性诊断

后续增加手动“兼容性诊断”入口。入口的最终位置可以在 TV 设置页、PC 设备详情页或两端同时提供，具体交互后续确定。

诊断样本确定放在 PC 端，而不是打包进 TV APK：

- PC 保存带版本和校验和的诊断样本清单。
- TV 通过现有鉴权 HTTP 通道播放或读取样本。
- 诊断结果回传 PC，写入独立的 verified observation。
- 样本可随 PC 版本更新，不要求重新发布 TV 应用。
- 样本必须明确来源和再分发许可，并控制总体积。

诊断应分组执行，避免一次运行所有组合。首批建议覆盖：

- H.264 High 1080p。
- HEVC Main 8-bit 1080p/4K。
- HEVC Main10 4K。
- AAC stereo 和 AAC 5.1/7.1。
- AC3/EAC3，在许可和构建条件允许时加入。
- MP4、Matroska、HLS TS 和 HLS fMP4。

诊断结果优先级高于终端声明能力，但仍受设备和输出环境指纹约束。

## 实施阶段

### P0：修复当前失败和基础信息错误

- 转码 fallback 输出 AAC stereo：`-ac 2 -ar 48000`。
- 音频映射允许无音轨输入。
- 保存 FFmpeg stderr、退出状态和失败阶段。
- Direct 响应返回真实容器 MIME，并在播放计划中显式携带 MIME。

### P1：能力快照和服务端持久化

- 设计带 schema/revision/fingerprint 的能力协议。
- TV 实现完整能力读取和变化检测。
- PC 按设备保存能力快照并处理过期。
- 播放解析改为从已授权设备上下文读取快照。

### P2：能力驱动 planner

- 建立 codec、profile、容器和 MIME 映射。
- 支持视频 copy + 音频转码等逐轨计划。
- 返回可解释的 reason codes 和有序 fallback plans。
- 把 PC 的转码能力、并发槽和负载纳入决策。

### P3：观测学习和手动诊断

- 保存真实播放成功和分类失败。
- 实现 suspect、临时 blacklist、TTL 和自动恢复。
- 增加 PC 端诊断样本和手动诊断入口。
- 在桌面端显示设备能力、决策原因和兼容性覆盖规则。

## 首阶段验收标准

- 支持 HEVC 的 TV 播放 HEVC 资源时自动优先 Direct，而不是默认完整转码。
- HEVC 视频兼容但多声道音频不兼容时，只转换音频。
- PC 端失败不会错误污染 TV 的 decoder blacklist。
- 单次媒体异常不会永久改变设备能力判断。
- 每次播放计划都能说明选择原因和下一条 fallback。

## 待确认事项

- 能力快照默认有效期。
- 手动诊断入口放在 TV、PC，还是两端同时提供。
- 首批诊断样本的具体编码参数、大小和许可证来源。
- HLS 转码默认使用 MPEG-TS 还是 fMP4。
- Blacklist 参数是否需要在桌面端开放高级配置。
