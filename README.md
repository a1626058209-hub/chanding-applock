# 禅定（ChanDing）

基于 **Root + LSPosed (`system_server`)** 的 Android 微信远程验证码应用锁，采用 **iOS 26 液态玻璃（Liquid Glass）** 浅色视觉设计（由 [Kyant0/AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass) AGSL 实时折射着色器驱动）。

把解锁指定应用的「钥匙」交给**信任的他人微信**——无需自建服务器与域名，每人独立配置即可使用。

---

## 核心特性

### 1. 系统框架底层强拦截（LSPosed 作用域仅勾选 `系统框架 (android)`）
* **启动与切回双拦截**：Hook `ActivityStarter.executeRequest` 与 `ActivityTaskManagerService.moveTaskToFront`，从桌面或最近任务打开锁定应用均强制弹出密码验证页。
* **解锁直达目标应用**：验证通过后由 `system_server`（UID 1000）直接拉起目标应用（兼容 ColorOS 16 关联启动限制与 OPPO 应用分身）。
* **划卡即杀 + 进程死亡重锁**：最近任务划掉卡片立即 `forceStopPackage` 强杀并撤销放行；主进程死亡自动重新上锁。
* **自定义限时到期静默强杀**（默认 40 分钟）：基于 `SystemClock.elapsedRealtime()` 与 `AlarmManager.ELAPSED_REALTIME_WAKEUP`，**息屏正常计时、修改系统时间无效**，到期不提醒直接强杀并重锁。
* **卸载重装锁定持久保留**：被锁应用被卸载后不会移出锁定列表，重新安装后立刻保持锁定。

### 2. 防篡改与主动微信报信
* **关闭锁定 / 修改规则强制验证**：取消任一应用锁定、更换推送渠道/密钥、修改限时或关闭防卸载，均需对方微信验证码确认。
* **防卸载 / 防清除数据 / 防停用**（适配 Android 16 `PackageManagerService$IPackageManagerImpl`）：
  * 拦截尝试后立即弹出验证页，并**自动静默向对方微信发送【篡改拦截警报】**。
  * 确需卸载或清数据时，可在「配置」页通过对方微信验证码申请 **5 分钟临时放行**。
* **进阶模式（可选，默认关闭）**：
  * 开启前弹出说明并二次确认；开启后锁定 **LSPosed 管理器（含寄生模式）与 Magisk / KernelSU / APatch**，打开它们与关闭进阶模式均需对方微信验证码。
  * 内置**「紧急强制卸载（联系不上对方）」**：无需验证码，二次确认后立刻向对方微信发送【紧急强制卸载警报】，彻底清空系统框架策略与全部应用锁定并直接卸载禅定。
* **重启模块掉线警报**：手机重启后若检测到 LSPosed 模块被停用/取消勾选，自动向对方微信发送【模块掉线警报】。
* **防重装纯数字加密指纹**：每条推送附带随机生成的 **8 位纯数字安装指纹**、递增消息序号 `#seq`、4 位纯数字 HMAC 校验码与首次安装时间；首次配置（含卸载重装后重配）自动向对方微信发送【初始化指纹通知】，卸载重装一眼暴露。
* **零废弃 API**：完全移除 `New XSharedPreferences`，App 侧使用 `MODE_PRIVATE` 同步落盘，通过带调用方 UID 鉴权的有序广播同步至 `system_server` 自有 `/data/system/wxapplock_policy.json`，彻底消除 LSPosed 2.3.0 废弃警告。

### 3. 零服务器双通道微信推送
* **Server酱 Turbo（默认推荐）**：对方微信扫码登录 `https://sct.ftqq.com` 30 秒免实名获取 `SCT...` SendKey（永久免费 5 条/天），一键复制网址发给对方即可。
* **PushPlus**：对方微信登录 `https://www.pushplus.plus` 获取 Token（实名后免费 200 条/天），同时支持单人 Token 与好友令牌 `to`。
* **纯数字解锁体验**：6 位一次性动态密码与校验码均为纯数字，验证页强制拉起纯 `0-9` 数字键盘。
* **自定义微信留言**：支持在「配置」页随时手打标题与正文，主动向对方微信发送自定义消息（自动附带本机加密指纹与递增序号）。

---

## 环境要求

* **Android 12 – Android 16**（已在 OPPO ColorOS 16 / Android 16 真机实测 7/7 项 Hook 全部命中）
* 已获取 **Root**（Magisk / KernelSU / APatch）并安装 **LSPosed**

---

## 快速上手

1. 前往本仓库 [Releases](../../releases) 下载最新正式版 APK 并安装。
2. 打开 **LSPosed 管理器** → 启用「**禅定**」→ 作用域**仅勾选「系统框架 (android)」** → **重启手机**。
3. （推荐）在系统设置中为「禅定」开启 **允许自启动**，确保重启掉线警报稳定触发。
4. 打开「禅定」→ 切到「**配置**」页 → 点「**复制网址**」发给对方的微信，让对方扫码登录拿到 `SendKey`（或 `PushPlus Token`）发给你。
5. 点「**填写配置**」填入密钥并保存 → 点「**测试推送**」确认对方微信收到 → 切回「**守戒**」页勾选需要锁定的应用即可。

---

## 紧急卸载方式（联系不上对方时）

* **已开启「进阶模式」**：直接在「配置」页点击 **「紧急强制卸载（联系不上对方）」** → 二次确认 → 系统会自动向对方微信发送警报、解除全部锁定并卸载「禅定」。
* **未开启「进阶模式」**：
  1. 打开 **LSPosed 管理器** → 关闭「**禅定**」模块开关（或取消勾选「系统框架」）。
  2. **重启手机**。
  3. 重启后所有被锁应用恢复正常，此时即可在桌面或系统设置中正常卸载「禅定」。

---

## 本地编译

1. 在项目根目录创建 `keystore.properties`（已被 `.gitignore` 忽略，切勿提交到仓库）：
   ```properties
   storeFile=.signing/your-release.jks
   storePassword=your_store_password
   keyAlias=your_alias
   keyPassword=your_key_password
   ```
2. 执行单测并构建签名 Release APK：
   ```bash
   ./gradlew testReleaseUnitTest assembleRelease
   ```
   产物路径：`app/build/outputs/apk/release/app-release.apk`。

---

## 开源协议

本项目基于 [MIT License](LICENSE) 开源。
