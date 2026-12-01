# Lomcn 传奇客户端源码分析：Android 移植实施笔记

研究对象：Lomcn 博客中的五篇“传奇源码分析-客户端(游戏逻辑处理源分析一至五)”，以及同博客的 SelGate、韩国新地图格式、DirectDraw 修复文章。

重要边界：五篇客户端流程文章主要描述 WindHorn / Mir2Ex（VC 客户端）及对应服务端流程。它们适合作为客户端状态机、消息队列、渲染和移动行为的架构参考；不能把其中所有字段布局、协议细节直接当成热血传奇十周年 Delphi 客户端的事实。具体线格式必须继续以目标 Delphi 源码、EDCode.pas、资源样本和实际解析结果交叉确认。

## 一、五篇客户端逻辑分析提炼

1. 游戏逻辑处理一：登录、选区、角色、切换游戏服
   - 启动先加载登录场景和图片资源，客户端按登录/角色/游戏状态分发网络消息。
   - 登录成功得到选区列表；选区请求返回真正角色服地址；角色阶段单独查询、选择角色。
   - 收到进入游戏响应后，不是直接显示地图：切换游戏处理状态、初始化游戏环境、连接 GameGate，并发送 SendRunLogin。
   - 服务端认证并加载角色后，才进入游戏初始化消息阶段。
   - 来源：https://www.cnblogs.com/lomcn/p/7147835.html

2. 游戏逻辑处理二：游戏服初始化消息
   - 游戏服初始化消息包括 SM_NEWMAP、SM_LOGON、SM_USERNAME、SM_MAPDESCRIPTION、SM_ABILITY、SM_SUBABILITY、SM_DAYCHANGING、SM_SENDUSEITEMS、SM_SENDMYMAGIC 等。
   - SM_NEWMAP 负责地图名/坐标等地图初始化数据，客户端据此调用地图加载；SM_LOGON 创建本地玩家对象并初始化角色外观、图片和魔法对象。
   - 登录完成后客户端还会请求物品清单（文章列出 CM_QUERYBAGITEMS），所以不能把 SM_LOGON 当作所有初始化工作已经完成。
   - 来源：https://www.cnblogs.com/lomcn/p/7147845.html

3. 游戏逻辑处理三：收包队列、可见对象、动画
   - Socket 收包先进入 PacketQ / 等待处理队列；游戏循环再分发到主角、其他玩家、NPC、怪物对象各自的消息队列。
   - 按对象类型创建/更新 Hero、NPC、Monster；通过 SM_TURN 等消息更新可见对象。
   - 游戏循环持续推进对象动作帧、移动状态、特效、地图绘制和角色绘制；不是收到一包就直接重绘一个静态快照。
   - 来源：https://www.cnblogs.com/lomcn/p/7147846.html

4. 游戏逻辑处理四：输入、寻路格、门、移动锁
   - 输入先判断点击目标是 UI、地面物品、NPC 还是地面移动。
   - 移动前检查目标地图格是否可走；遇到门先发送开门请求，否则发送 CM_WALK。
   - 开始移动时保存旧坐标/方向，设置输入锁与动作锁，设置走路帧和速度，再由渲染循环滚动地图、绘制角色。
   - 来源：https://www.cnblogs.com/lomcn/p/7147848.html

5. 游戏逻辑处理五：服务端移动处理与客户端确认
   - 服务端处理移动命令时验证玩家状态、下一格、门状态和地图可移动性；成功后广播移动事件。
   - 客户端收到动作失败响应时回滚旧位置、恢复站立帧并解除锁；收到成功响应时解除移动锁。
   - 其他玩家/NPC/怪物的移动由对应对象的动作帧和位移补偿处理。
   - 来源：https://www.cnblogs.com/lomcn/p/7147849.html

## 二、同博客补充文章

- SelGate 服务器：角色服务器是独立阶段；接收客户端角色操作后转发给 DBSrv，接收处理结果再回送客户端。文章描述了心跳、会话信息和转发封包。参考：https://www.cnblogs.com/lomcn/p/7147870.html
- 韩国新地图格式：文章列出另一代地图头和单元结构（含扩展字段、异或处理和背景图索引位掩码）。它不是默认可套用到十周年资源的格式；必须先识别本地 .map 文件头和版本，再选解析器。参考：https://www.cnblogs.com/lomcn/p/7598787.html
- UndelphiX / DXDraw 拖动黑屏：文章指出窗口进入/退出尺寸移动时触发 Finalize / Initialize 可能导致拖动黑屏。Android 没有同样的 Win32 消息处理路径，不能照搬补丁；可借鉴的是检查 Surface 生命周期、尺寸变化、渲染资源释放/重建时机。参考：https://www.cnblogs.com/lomcn/p/7598791.html

## 三、对 Android 当前实现的直接修正方向

1. 阶段边界必须真实存在：登录服 -> 选区响应 -> 角色服连接/查询 -> 角色选择 -> SM_STARTPLAY -> 游戏服连接 -> SendRunLogin 握手 -> 游戏初始化消息。模拟服务端也要逐阶段应答，不允许 UI 直接跳过中间阶段。
2. 修正当前“525 后直发 50/51”的假握手：当前 Android 模拟器的 completeRunServerLogin() 直接合成 SM_LOGON 和 SM_NEWMAP，但未实现原版 SendRunLogin 请求/服务端认证边界。应先从目标 Delphi 源码核实该握手包的字段和封包，再按请求-响应顺序模拟。
3. 初始化数据分消息交付：地图、角色、地图描述、能力、子能力、时钟/环境、装备、魔法、背包应成为独立消息/事件；地图加载以本地地图文件解析结果为准，不能用“比奇省 + 固定坐标”的字符串快照代替。
4. 移动必须由地图与服务器双重确认：本地地图格负责阻挡/门检测；服务端模拟器负责确定性地回 GOOD/FAIL 或目标版本对应的原版响应；失败回滚旧位置，成功解除输入锁；八方向连续输入由帧循环推进，不应每次点击瞬移一格。
5. 对象更新与绘制解耦：收包线程/回调只入队；主线程游戏循环消费消息、更新主角和可见对象的动作帧，再绘制地图、对象、特效和 UI。
6. 资源格式必须按数据集版本识别：WIL/WIX、MAP 等解析应以十周年本地资源样本和 Delphi 源码为准；韩国地图扩展格式只作为候选兼容格式，不得误用于老格式。
7. Android 渲染生命周期：重点检查 Surface 创建、尺寸变化、暂停/恢复、纹理缓存释放和重建，防止类似 DXDraw 资源生命周期问题在 Android 上重现。

## 四、实施顺序 / 验收边界

- P0：核对 Delphi SendRunLogin、游戏服认证及 SM_NEWMAP / SM_LOGON 的实际顺序和字段。
- P1：拆分本地模拟服务端阶段，严格按收到的响应推进 UI；注册、登录、选区、角色数据用固定可预测的模拟数据。
- P2：实现本地 MAP/WIL/WIX 真实数据读取和地图格可行走判断。
- P3：实现角色帧动画、连续八方向移动、服务端成功/失败反馈与回滚。
- P4：补齐游戏初始化消息与 NPC/怪物/玩家可见对象更新。
- 验收：APK 构建成功只证明可编译；最终视觉、素材正确性和手机触控移动由用户实机验收，不用模拟器截图冒充通过。

## 五、补充核实：Delphi SendRunLogin 的实际内容

已进一步直接检查 `lzxsz/MIR2` 的 Delphi 客户端源码：

- `GameOfMir/MirClient/ClMain.pas` 的 `TfrmMain.SendRunLogin` 使用 `EncodeString` 编码字符串后直接 `SendSocket`，并不是先拼接 `TDefaultMessage` 头。
- 字符串格式为 `**LoginId/CharName/Certification/CLIENT_VERSION_NUMBER/RUNLOGINCODE`。
- `GameOfMir/MirClient/Grobal2.pas` 定义 `CLIENT_VERSION_NUMBER = 120040918`。
- `GameOfMir/MirClient/Share.pas` 定义 `RUNLOGINCODE = 9`。
- 客户端在游戏连接阶段建立连接后调用 `SendRunLogin`；因此 Android 侧应保留“游戏服连接成功 -> 发送原始登录字符串 -> 等待游戏服接受 -> 接收游戏初始化消息”的阶段顺序。

本次 Android 提交已将上述字符串格式和两个源码常量纳入本地 GameGate 模拟，并用现有 6-bit 编解码器做往返校验。**这只验证本地模拟数据形状和编码往返，不代表已连通真实 GameGate，也不代表认证算法已完全移植。** 仍需继续核对目标十周年客户端版本与服务端对认证字符串的处理。

源码位置：
- `https://github.com/lzxsz/MIR2/blob/master/GameOfMir/MirClient/ClMain.pas#L3475-L3504`
- `https://github.com/lzxsz/MIR2/blob/master/GameOfMir/MirClient/Grobal2.pas#L8-L12`
- `https://github.com/lzxsz/MIR2/blob/master/GameOfMir/MirClient/Share.pas#L1-L10`
