-- 增量迁移脚本：新增 AI RAG 自定义知识库文档表并预置初始数码科普与选购指南文档
CREATE TABLE IF NOT EXISTS `ai_knowledge_docs` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '知识文档主键',
  `title` varchar(150) NOT NULL COMMENT '文档标题',
  `category` varchar(40) NOT NULL DEFAULT 'GUIDE' COMMENT '知识分类：BUYING_GUIDE/HARDWARE_GLOSSARY/FAQ/BRAND_POLICY/CUSTOM',
  `tags` varchar(255) NOT NULL DEFAULT '' COMMENT '逗号分隔关键词标签',
  `source_filename` varchar(200) NOT NULL DEFAULT '' COMMENT '导入来源文件名（在线新建为空）',
  `content` mediumtext NOT NULL COMMENT '知识正文内容（Markdown 或纯文本）',
  `enabled` tinyint NOT NULL DEFAULT 1 COMMENT '是否参与 RAG 索引：1启用 / 0停用',
  `created_by` bigint NULL DEFAULT NULL COMMENT '创建管理员 ID',
  `updated_by` bigint NULL DEFAULT NULL COMMENT '最后更新管理员 ID',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` tinyint NOT NULL DEFAULT 0 COMMENT '逻辑删除标记',
  PRIMARY KEY (`id`),
  KEY `idx_ai_kb_category_enabled` (`category`, `enabled`, `deleted`),
  KEY `idx_ai_kb_updated` (`updated_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='AI RAG 自定义知识库文档表';

-- 预置初始知识文档（按标题幂等写入，重复执行不会产生重复记录）
INSERT INTO `ai_knowledge_docs` (`title`, `category`, `tags`, `source_filename`, `content`, `enabled`)
SELECT '智能手机预算分段与场景选购指南', 'BUYING_GUIDE', '手机选购,预算分段,续航,影像,存储版本', 'seed-phone-buying-guide.md',
'## 2000 元以下入门与长续航区间

这一价位优先关注电池容量（建议 5500mAh 以上）、系统流畅度与日常信号表现，不建议为了高像素噱头牺牲处理器能效。存储版本建议 8GB+256GB 起步，重度聊天和拍照用户尽量选 12GB+256GB，避免一年后空间告警。

## 2000 至 4000 元性价比与中端主力区间

该区间是性能与质感最均衡的甜点段，常见配置为次旗舰处理器、1.5K 高频护眼直屏或等深微曲屏、金属中框以及 80W–120W 快充。游戏用户优先看持续帧率与散热面积；拍照用户优先看主摄是否带 OIS 光学防抖以及是否配备独立直立长焦镜头。

## 4000 至 6000 元及以上全能旗舰区间

旗舰机型核心差异集中在影像系统（大底主摄、潜望长焦、影像联名色彩）、机身工艺（IP68/IP69 防尘防水、无线充电、超声波指纹）与卫星通信等扩展能力。若计划使用 3–4 年，建议直接选择 16GB+512GB 版本，并重点对比实际握持重量与镜头模组凸起手感。', 1
WHERE NOT EXISTS (SELECT 1 FROM `ai_knowledge_docs` WHERE `title` = '智能手机预算分段与场景选购指南' AND `deleted` = 0);

INSERT INTO `ai_knowledge_docs` (`title`, `category`, `tags`, `source_filename`, `content`, `enabled`)
SELECT '核心硬件参数术语科普手册', 'HARDWARE_GLOSSARY', 'SoC制程,LTPO,PWM调光,LPDDR5X,UFS4.0,显存位宽,ANC降噪', 'seed-hardware-glossary.md',
'## 处理器制程与能效比

芯片制程（如 3nm、4nm）体现晶体管微缩程度，通常制程越先进，同性能下功耗越低、发热更小。但实际体验不仅看制程数字，更要看 CPU 架构、缓存容量、GPU 规模以及整机散热与调度策略。

## 屏幕 LTPO 与高频 PWM 调光

LTPO（低温多晶氧化物）允许 OLED 屏幕在 1Hz–120Hz 之间动态切换刷新率，静态阅读更省电、滑动更顺滑。高频 PWM 调光（通常 2160Hz 以上）或全亮度类 DC 调光能显著降低暗光环境下的屏幕频闪，适合夜间长时间阅读用户。

## 内存与闪存规格（LPDDR5X / UFS 4.0）

LPDDR5X 决定后台多任务保活和带宽吞吐；UFS 4.0 决定大型游戏加载、应用安装与 4K 视频素材读写速度。两者搭配旗舰 SoC 能明显减少冷启动卡顿。

## 显卡显存容量、位宽与整机功耗释放（TGP）

独立显卡在 2K/4K 游戏与本地 AI 推理中高度依赖显存容量（建议 12GB 及以上面向高分辨率或本地大模型）与显存带宽（位宽 × 显存速率）。轻薄本和游戏本选购时还需看 GPU 的实际 TGP 功耗释放，同型号显卡低功耗版与满血版性能差距可达 20%–35%。

## 耳机主动降噪（ANC）与音频编解码

主动降噪通过麦克风采集外界噪音并生成反向声波抵消，对地铁、飞机等低频轰鸣效果最显著。蓝牙音频编解码常见有 AAC（苹果生态稳定）、LDAC / LHDC（安卓高码率无线传输）与 aptX Adaptive（兼顾低延迟与音质）。', 1
WHERE NOT EXISTS (SELECT 1 FROM `ai_knowledge_docs` WHERE `title` = '核心硬件参数术语科普手册' AND `deleted` = 0);

INSERT INTO `ai_knowledge_docs` (`title`, `category`, `tags`, `source_filename`, `content`, `enabled`)
SELECT '平板电脑、笔记本与蓝牙耳机选购要点', 'BUYING_GUIDE', '平板选购,笔记本选购,蓝牙耳机,TWS,生态协同', 'seed-multi-device-guide.md',
'## 平板电脑选购建议

平板首要考虑用途与手机生态联动：记笔记和绘图标配低延迟手写笔与高刷防眩光屏；影音追剧重点看 OLED/高亮度 LCD 屏幕与四扬声器/六扬声器外放；轻办公需确认是否支持桌面级窗口模式和磁吸键盘配件。同品牌手机平板往往支持跨屏互联、剪贴板共享与通信共享。

## 笔记本电脑形态与屏幕挑选

轻薄本注重 1.1kg–1.4kg 便携重量、长续航与静音表现，适合文档办公、编程与通勤；全能本兼顾核显/中端独显与高色域屏幕，适合照片剪辑与轻度 3D；游戏本优先考察双烤散热、满血独显与内存硬盘双插槽扩展性。屏幕建议认准 100% sRGB 或 100% DCI-P3 色域、亮度 400nit 以上。

## 蓝牙耳机（TWS / 头戴）挑选思路

日常通勤优先选入耳式主动降噪耳机并留意通透模式自然度；耳道敏感或长时间佩戴可考虑半入耳或开放式气传导耳机。跨设备办公用户建议选择支持双设备同时连接与无缝切换的型号；手游玩家则需关注低延迟游戏模式表现。', 1
WHERE NOT EXISTS (SELECT 1 FROM `ai_knowledge_docs` WHERE `title` = '平板电脑、笔记本与蓝牙耳机选购要点' AND `deleted` = 0);

INSERT INTO `ai_knowledge_docs` (`title`, `category`, `tags`, `source_filename`, `content`, `enabled`)
SELECT '平台功能与 AI 选机助手常见问题（FAQ）', 'FAQ', '常见问题,AI助手,参数纠错,对比导出,SKU报价', 'seed-platform-faq.md',
'## 为什么同一款机型详情页里会有多个价格

机型列表默认展示该设备的官方起售价或主力参考价，而进入设备详情页后可查看不同内存/存储版本（SKU）对应的具体报价。若需比对具体配置差价，可在详情页切换版本或向 AI 助手直接询问目标型号的 SKU 报价。

## AI 助手的数据来源可靠吗

本站 AI 助手采用「实时结构化查询 + RAG 混合知识库」双通道机制：涉及具体机型的价格、电池、芯片、屏幕、发售时间和热度榜时，AI 会实时调用站内数据库查询工具，不凭空编造数据；涉及选购思路、硬件术语、站点规则和评测观点时，AI 会检索站内知识库并注明参考来源。

## 如何反馈错误参数并跟踪审核结果

登录账号后进入对应设备详情页，在「规格参数」区域点击「提交纠错」，填写建议修改值与官方来源说明即可提交工单。随后可在「我的」页面随时查看待审核、已通过或已驳回进度；管理员审核通过后会自动回写允许修正的参数并刷新页面缓存。', 1
WHERE NOT EXISTS (SELECT 1 FROM `ai_knowledge_docs` WHERE `title` = '平台功能与 AI 选机助手常见问题（FAQ）' AND `deleted` = 0);

-- 追加 5 篇基于国家法规、国际标准组织（USB-IF / VESA / IEC / IEEE）与官方技术规范整理的权威参考文档
INSERT INTO `ai_knowledge_docs` (`title`, `category`, `tags`, `source_filename`, `content`, `enabled`)
SELECT '手机与电脑国家三包及网购七日无理由退货权威规范', 'BRAND_POLICY', '国家三包,7天退货,15天换货,七日无理由退货,拆封激活,售后维权', 'authority-consumer-warranty.md',
'## 移动电话机（手机）国家三包期限与退换修规则

依据《移动电话机商品修理更换退货责任规定》，手机主机发生性能故障时按购买凭证日期享受法定三包：自售出之日起 7 日内，消费者可选择退货、换货或修理（退货按发票价格一次退清货款）；第 8 日至第 15 日内出现性能故障，可选择换货或修理；主机三包有效期一般为 1 年（电池等附件通常 6 个月），有效期内经两次修理仍不能正常使用的，凭修理记录和有效凭证免费更换同型号同规格主机。

## 微型计算机（笔记本与台式机）三包与主要部件质保

依据《微型计算机商品修理更换退货责任规定》，主机或随机外设在 7 日内出现性能故障可退、换、修；8 至 15 日内可换货或修理。整机三包有效期通常为 1 年，主板、CPU、显卡、内存、硬盘、电源等主要部件的法定三包有效期一般为 2 年（部分品牌商用/高端型号提供更长保修），期间出现非人为性能故障由维修方免费维修或更换主要部件。

## 网购七日无理由退货与拆封激活界定

依据《消费者权益保护法实施条例》及最高人民法院网络消费纠纷司法解释，消费者自签收次日起 7 日内享有网购无理由退货权；出于查验、核对外观和功能需要而进行的合理拆封，不得直接认定为商品不完好，商家不得仅以“已拆封”拒绝退货。但若商家在售前已以显著方式提示并经消费者确认，手机、笔记本等电子设备一旦联网激活、绑定账号或预装系统授权导致不可逆价值贬损，可能不再适用无理由退货。

## 验机与售后维权实操建议

网购高价数码设备签收时建议录制开箱视频，先检查外包装塑封、序列号（SN/IMEI）一致性及机身外观，确认满意后再联网激活；若发现硬件故障，优先走国家质量三包通道（质量问题不受激活限制），保留发票/电子凭证与官方检测单作为维权依据。

来源参考：国家市场监管部门《移动电话机商品修理更换退货责任规定》《微型计算机商品修理更换退货责任规定》《消费者权益保护法实施条例》。', 1
WHERE NOT EXISTS (SELECT 1 FROM `ai_knowledge_docs` WHERE `title` = '手机与电脑国家三包及网购七日无理由退货权威规范' AND `deleted` = 0);

INSERT INTO `ai_knowledge_docs` (`title`, `category`, `tags`, `source_filename`, `content`, `enabled`)
SELECT 'USB4、雷电 4/5 与快充协议及 Wi-Fi 7 权威技术规范', 'HARDWARE_GLOSSARY', 'USB4,Thunderbolt4,Thunderbolt5,PD3.1,240W,UFCS融合快充,Wi-Fi7,MLO', 'authority-usb-charging-wifi7.md',
'## USB4 与 Thunderbolt 4 / 5 接口带宽与强制要求对比

三者均采用 USB Type-C 物理形态，但下限保证不同。USB4（Gen 3x2）最高 40Gbps，但 PCIe 隧道、供电与双屏输出在规范中多为可选项，不同机型实际能力差异较大；Intel 主导的 Thunderbolt 4 锁定 40Gbps 双向带宽，强制要求支持 PCIe 隧道、双 4K 或单 8K 显示输出、至少 15W 供电与 DMA 安全保护，相当于“全功能高下限版 USB4”。新一代 USB4 2.0 与 Thunderbolt 5 将双向带宽提升至 80Gbps，其中 Thunderbolt 5 支持带宽增强非对称模式（最高 120Gbps 视频输出 + 40Gbps 接收）及最高 240W PD 供电，面向多 8K 高刷显示与外置显卡场景。

## USB PD 3.1 EPR（240W）与 E-Marker 线缆规范

USB-IF 发布的 USB PD 3.1 在原有 SPR 标准功率范围（5V/9V/15V/20V，上限 100W）之外，新增 EPR 扩展功率范围：增加 28V（140W）、36V（180W）、48V（240W）三档固定电压以及 15V–28V/36V/48V 可调电压（AVS）。超过 100W（20V/5A）传输时，必须配合内置新一代 E-Marker 芯片且额定 50V/5A 的 240W 专用 Type-C 线缆。

## UFCS 融合快充标准与跨品牌兼容

UFCS（《移动终端融合快充技术规范》）由中国信通院联合华为、小米、OPPO、vivo 等厂商制定，核心目标是打破各品牌私有快充壁垒，通过统一数字握手协议和宽范围连续动态调压，让不同品牌的手机、平板与充电器实现安全高效的跨品牌快充互通，并内置过压、过流与过温端到端保护。

## Wi-Fi 7（IEEE 802.11be）核心升级特性

相比 Wi-Fi 6，Wi-Fi 7 引入四项关键升级：一是在支持 6GHz 频段的地区将单信道最大带宽从 160MHz 翻倍至 320MHz；二是 MLO（多链路操作），允许终端同时聚合 2.4GHz、5GHz 等多频段并发收发，显著降低游戏延迟并减少单频拥堵丢包；三是调制方式从 1024-QAM 升级至 4096-QAM（4K-QAM），单位频谱效率提升约 20%；四是前导码打孔（Preamble Puncturing），遇到局部干扰时可绕开受干扰子信道继续利用其余频宽。

来源参考：USB-IF 官方规范、Intel Thunderbolt 技术文档、中国信通院 UFCS 融合快充标准、IEEE 802.11be / Wi-Fi Alliance 规范。', 1
WHERE NOT EXISTS (SELECT 1 FROM `ai_knowledge_docs` WHERE `title` = 'USB4、雷电 4/5 与快充协议及 Wi-Fi 7 权威技术规范' AND `deleted` = 0);

INSERT INTO `ai_knowledge_docs` (`title`, `category`, `tags`, `source_filename`, `content`, `enabled`)
SELECT 'VESA DisplayHDR True Black、色域色准与莱茵护眼权威标准', 'HARDWARE_GLOSSARY', 'VESA,DisplayHDR,TrueBlack,OLED亮度,DCI-P3,DeltaE,莱茵硬件低蓝光', 'authority-display-hdr-eye-care.md',
'## VESA DisplayHDR True Black 400 / 500 / 600 指标对比

VESA DisplayHDR True Black 是视频电子标准协会专门针对 OLED 与 MicroLED 等自发光屏幕制定的 HDR 认证体系。三个主流级别的核心门槛均要求黑场亮度上限 ≤ 0.0005 nits（像素级完全熄灭、无 LCD 背光光晕、静态对比度理论趋近无穷大），差异主要体现在峰值亮度与全屏持续亮度：True Black 400 要求峰值 ≥ 400 nits、全屏持续 ≥ 250 nits；True Black 500 要求峰值 ≥ 500 nits、全屏持续 ≥ 300 nits；True Black 600 要求峰值 ≥ 600 nits、全屏持续 ≥ 350 nits，等级越高越能缓解 OLED 自动亮度限制（ABL）导致的画面压暗。

## 色域覆盖（sRGB / DCI-P3）与色准 ΔE 判读

依据 VESA DisplayHDR CTS 1.2 及行业通用评测规范：日常网页浏览和 Windows 常规内容主要遵循 sRGB 色域；HDR 影视与高端手机/笔记本创作屏普遍看重 DCI-P3 广色域（True Black 认证通常要求 DCI-P3 覆盖率 ≥ 95%）。色准用平均 ΔE（Delta E）衡量，数值越小色彩还原越精准：ΔE < 2 属于肉眼基本难以分辨偏差的专业级水准，ΔE < 1 代表顶级出厂逐台校色水平，适合修图与视频调色。

## 德国莱茵 TÜV 硬件级低蓝光与软件护眼的区别

传统“软件护眼模式”通过系统大幅降低蓝色通道增益实现，容易造成屏幕明显发黄失真。德国莱茵 TÜV 硬件级低蓝光认证要求从面板发光材料或背光光谱源头优化，将高能有害短波蓝光峰值（415–455nm）偏移至更温和波段（460nm 以上），在保持准确色温与观感的同时降低有害蓝光比例；选购长时间办公或夜间阅读设备时，可结合无频闪认证与高频 PWM / 类 DC 调光综合判断。

来源参考：VESA DisplayHDR 官方合规测试规范（CTS 1.2）、TÜV Rheinland 德国莱茵显示护眼认证说明。', 1
WHERE NOT EXISTS (SELECT 1 FROM `ai_knowledge_docs` WHERE `title` = 'VESA DisplayHDR True Black、色域色准与莱茵护眼权威标准' AND `deleted` = 0);

INSERT INTO `ai_knowledge_docs` (`title`, `category`, `tags`, `source_filename`, `content`, `enabled`)
SELECT '锂电池循环寿命、官方保养指南与民航充电宝 3C 乘机新规', 'FAQ', '电池健康,循环次数,80%容量,民航局,充电宝,100Wh,3C认证,登机规定', 'authority-battery-caac-rules.md',
'## 锂电池循环次数与 80% 健康度含义

以 Apple 官方锂离子电池设计规范为例：iPhone 14 及更早机型按理想条件下 500 次完整充电循环后保留约 80% 原始容量设计；iPhone 15 及更新机型、iPad 与 Mac 笔记本电池循环寿命设计标准已提升至 1000 次循环保留 80% 原始容量（1 次循环指累计消耗 100% 电量，不等于插拔一次充电器）。电池健康度降到 80% 是行业公认的化学衰减拐点，并非强制报废线——若无明显续航雪崩、跳电或意外关机仍可继续使用，出现“建议维修”或频繁关机时建议前往官方售后更换原厂电池。

## 官方推荐的锂电池日常保养策略

高温与长时间满电高压是加速锂电池老化的两大主因。官方建议理想使用温度为 16°C 至 22°C，尽量避免 35°C 以上高温暴晒（如夏季密闭车内）或边重度游戏边高功率快充；日常开启系统的“优化电池充电”或“80% 充电上限”功能，可显著减少电池长期处于 100% 满充状态的时间；设备长期闲置存放时建议将电量保持在 50% 左右并关机存放于阴凉干燥处。

## 中国民航局充电宝与锂电池乘机能量分级（100Wh / 160Wh）

依据中国民航局现行锂电池航空运输管理规定，旅客携带充电宝及备用锂电池按额定能量（Wh = 电压 V × 容量 Ah）严格分级：额定能量 ≤ 100Wh 可免审批随身携带（常见 10000mAh/20000mAh 3.7V 充电宝约 37Wh/74Wh 均合规）；100Wh < 额定能量 ≤ 160Wh 须提前向航空公司申报并获批准后随身携带（通常限带不超过 2 块）；额定能量 > 160Wh 或未清晰标注额定能量/容量参数的充电宝严禁携带登机。

## 民航境内航班 3C 认证标识强制要求与托运禁令

自 2025 年 6 月 28 日起，中国民航局全面强化境内航班携带充电宝查验：旅客随身携带的充电宝必须具有清晰、完整的国家 3C（CCC）强制性认证标识，无 3C 标识、标识磨损模糊或属于官方召回批次的型号一律禁止登机。同时充电宝与备用锂电池严禁放入托运行李，只能随身或置于手提行李携带，且在飞机飞行全程严禁使用充电宝为电子设备充电。

来源参考：Apple 官方电池服务与循环寿命支持文档、中国民用航空局锂电池及充电宝航空运输安全规定。', 1
WHERE NOT EXISTS (SELECT 1 FROM `ai_knowledge_docs` WHERE `title` = '锂电池循环寿命、官方保养指南与民航充电宝 3C 乘机新规' AND `deleted` = 0);

INSERT INTO `ai_knowledge_docs` (`title`, `category`, `tags`, `source_filename`, `content`, `enabled`)
SELECT 'IEC 60529 防尘防水等级（IP68 / IP69 / IP69K）权威解读', 'HARDWARE_GLOSSARY', 'IEC60529,IP68,IP69,IP69K,防尘防水,高温高压,进液保修', 'authority-iec60529-ip-ratings.md',
'## IP 代码两位数字含义与 IP6X 完全防尘

IP（Ingress Protection）外壳防护等级源自国际电工委员会 IEC 60529 标准，由两位特征数字构成：第一位（0–6）代表防尘与防固体异物等级，第二位（0–9）代表防水等级。手机旗舰常见的 IP6X 属于防尘最高级，要求在负压粉尘试验箱中测试后外壳内部完全无灰尘侵入。

## IP68 持续静压浸水测试规范

IP68 代表 6 级防尘与 8 级持续浸水防护，其具体水深与时长须严于 IP67（水下 1 米 30 分钟）并由厂商明示测试条件（手机常见为静态清水 1.5 米至 2 米浸泡 30 分钟以上，部分机型标称更深）。需注意 IP68 考察的是常温静态清水下的静水压密封能力，并非针对流动冲击或腐蚀性液体。

## IP69 与 IP69K 高温高压喷淋测试区别

IEC 60529 标准中的 IP69（以及源自德国车辆标准 DIN 40050-9 / ISO 20653 的 IP69K）测试的是高温高压近距离喷淋冲击：通常采用约 80°C 热水、高压喷嘴（约 80–100 bar / 约 1450 psi）、近距离（10–15cm）从 0°/30°/60°/90° 多角度持续冲刷外壳，检验设备抵御高压水枪、热水溅射等动压冲击的能力。

## 手机防水常见认知误区与进液保修边界

第一，IP69 与 IP68 属于不同防护维度，不存在自动包含关系——能扛高温高压喷淋不等于一定满足长时间深水静压浸泡，因此高防护手机往往会同时标注“IP68 + IP69”。第二，机身防水胶圈和密封胶会随日常摔落、拆修与老化逐步衰减，且海水、温泉、肥皂水、饮料和桑拿蒸汽极易破坏密封结构。第三，各主流品牌官方条款普遍明确“浸液导致的损坏不在免费保修范围内”，防尘防水应视为意外防护兜底而非主动下水拍摄保证。

来源参考：国际电工委员会 IEC 60529 外壳防护等级标准、ISO 20653 防护规范及主流终端厂商保修条款。', 1
WHERE NOT EXISTS (SELECT 1 FROM `ai_knowledge_docs` WHERE `title` = 'IEC 60529 防尘防水等级（IP68 / IP69 / IP69K）权威解读' AND `deleted` = 0);
