<div align="center">

# OnePlusKey

**自定义一加 / ColorOS 侧键与双击背面的功能**

</div>

---

OnePlusKey 通过 Hook 系统框架里的侧键监听逻辑，拦截侧键事件并按配置执行动作。  
除常见的打开 Activity、发送 Intent、执行 Shell 命令外，还添加了即圈即搜、数字助理、Google 智能镜头等功能。  
同时允许调用 ColorOS 内置的快捷键功能，或者将按键事件交给系统快捷键功能处理。  
另外用加速度计识别「双击背面」，可以和侧键手势一样绑定动作。  

## 功能展示

### 主界面

顶部卡片显示模块是否已生效，下面是总开关、侧键手势列表，以及「背面敲击」（双击背面手势与调试入口）。  
每项直接显示当前绑定的动作，点击进入编辑页。

<img src="Screenshots/main-screen.jpg" width="280" alt="主界面：模块状态、总开关、侧键手势与背面敲击">

### 动作选择

每个手势的动作都从这个下拉列表里选，列出的动作均可直接使用：

- **动作类型**：
  - 跟随系统快捷键设置：把按键交还给系统，执行系统「快捷键」设置里当前选择的功能
  - ColorOS 快捷键功能：临时把系统快捷键切换为选定的功能来执行，执行后恢复原来的设置
  - 即圈即搜（Circle to Search）：对 Google app 伪装机型后触发屏幕搜索
  - 数字助理：触发已设定的默认数字助理
  - Gemini / Google 智能镜头：依赖 Google app 实现
  - 支付宝 / 微信：扫一扫、付款码、收款码
  - 设备控制器：打开系统的[设备控制](https://developer.android.com/develop/ui/views/device-control)面板
  - 打开应用 / 打开指定 Activity / 发送 Intent / 执行 Shell 命令

<img src="Screenshots/action-list.jpg" width="280" alt="动作下拉列表">

### 手势设置
编辑页集中放置单个手势的全部选项：动作、震动反馈、息屏时的行为，以及触发延迟

- 每个手势可单独设置是否震动反馈、息屏时的行为（不执行 / 解锁后执行 / 不亮屏直接执行）
- 「解锁后执行」会点亮屏幕并请求解锁，解锁成功才执行，适合付款码这类需要在锁屏后使用的动作；亮屏但停在锁屏时同样生效
- 长按时长、连击间隔分别在长按、双击的编辑页里调；编辑页改动点「保存」才生效
- 当选择数字助理时，提供设置系统数字助理的入口

<img src="Screenshots/gesture-editor.jpg" width="280" alt="编辑页：动作、震动反馈、息屏时解锁后执行与连击间隔">

### 双击背面
灵感来自 Pixel 的「快速轻敲」（Quick Tap）。一加 13T 系统自带的「敲击后壳两次」依赖本机没有的专用传感器，无法使用；本模块改用加速度计独立实现识别，不使用 Google 的模型或代码。

亮屏且已解锁时用加速度计识别在手机背面快速敲两下，会排除敲屏幕、敲边框、晃动和把手机放到桌上等情况；息屏或锁屏时不订阅传感器，不额外耗电。

- 「背面敲击调试」页显示系统识别状态（采样率、生效参数、触发次数与记录），以及本页的实时波形和每次敲击的判定结果（力度不足、方向不符、间隔太长等）
- 敲击力度阈值和两下最大间隔在调试页调整，点「保存」后生效
- 停留在调试页时识别到双击只震动提示，不执行已绑定的动作

<img src="Screenshots/back-tap-debug.jpg" width="280" alt="背面敲击调试：系统识别记录、实时波形与判定结果">

## 测试环境
| 项目 | 版本 |
|---|---|
| 设备 | 一加 13T（PKX110） |
| 系统 | ColorOS PKX110_17.0.1.201(CN01)（Android 17） |
| Root | [Magisk 31.1](https://github.com/topjohnwu/Magisk/releases/tag/v31.1) |
| Zygisk | [Zygisk Next 1.5.3](https://github.com/Dr-TSNG/ZygiskNext/releases) |
| Xposed 框架 | [Vector v2.2](https://github.com/JingMatrix/Vector/releases/tag/v2.2) |
| Google App | [Google 17.80.14.ve.arm64](https://play.google.com/store/apps/details?id=com.google.android.googlequicksearchbox) |
| 微信 | 8.0.80 |
| 支付宝 | 12.12.36.7600 |
## 致谢
- [OplusKeyHook](https://github.com/siowu/OplusKeyHook)：侧键拦截思路
- [Eta](https://github.com/Mangi-11/Eta)：测试时使用的自定义数字助理
- [Claude Code](https://claude.ai)：方案探索与代码编写
- [ばっどがーる](https://badgirl-anime.com)：等待代码编写和编译时看的动画
