# Final Assignment for Spring Boot

基于 **Spring Boot 4 + Vue 3 + MyBatis-Plus + Spring Security JWT + Redis** 构建的前后端分离数码硬件图鉴、多机参数对比、创作投稿审核、AI 选机与 RAG 知识库及全站日志审计系统。

**项目结构**

```text
final-assignment-for-springboot/
├── backend/                              
│   ├── pom.xml
│   ├── src/main/java/com/example/backend/
│   │   ├── common/                       
│   │   ├── config/                       
│   │   ├── controller/                   
│   │   ├── dto/                          
│   │   ├── entity/                      
│   │   ├── exception/                    
│   │   ├── handler/                      
│   │   ├── mapper/                       
│   │   ├── service/                      
│   │   ├── util/                         
│   │   └── vo/                           
│   ├── src/main/resources/application.yml
│   ├── src/test/                         
│   └── storage/
│       ├── images/                       
│       └── uploads/                      
├── frontend/                             
│   ├── tests/
│   ├── package.json
│   ├── vite.config.js                   
│   └── src/
│       ├── api/                         
│       ├── components/                   
│       ├── router/                       
│       ├── utils/                        
│       └── views/                        
├── sql/
│   ├── add_*.sql
│   ├── repair_phone_batteries.sql
│   ├── device_db.sql
│   └── init.sql
└── docs/
    ├── apifox-openapi.json               
    └── 数据库设计文档.md
```

## 参数纠错

审核通过后以基础规格为准。详情和 AI 查询会隐藏已识别的重复项，保留原始来源记录。具体规则见[数据库设计](docs/数据库设计文档.md)和[电池容量核对](docs/手机电池容量核对.md)。

登录后从设备详情的「规格参数」进入「参数纠错」。每张工单提交一个字段和依据。在「我的 → 我的纠错」查看进度或撤回待审核工单。其他管理员在「审核中心」核对原值、建议值和依据，通过后自动更新设备，驳回时必须填写理由。两种审核结果都可在「审计日志」查看。

## 环境配置与初始化提示

**已有库升级**先备份并暂停写入，再按[服务器清单第 3 节](docs/服务器端交付与测试清单.md#32-新表核验与数据对账)检查用户表、纠错审计、收藏版本、AI 配置、创作中心、投稿来源、详细规格和电池数据。按缺项执行，核对 17 张业务表。已有库禁止导入下方初始化文件。

旧稿只有在已发布、作者为管理员且没有审校记录时才保留后台直编权限。其余旧稿（含来源不明的草稿）由作者在创作中心送审。后台可下架已发布的投稿，重新发布必须再次审核。

后端使用 Java 17。启动前设置 `DB_USERNAME` 和 `DB_PASSWORD`。MySQL 默认连接本机 3306 端口的 `device_db`，可通过 `DB_HOST`、`DB_PORT`、`DB_NAME` 调整。Redis 可配置 `REDIS_HOST`、`REDIS_PORT`、`REDIS_PASSWORD` 和 `REDIS_DB`。

- **本机凭据**可在用户目录的 `.config/device-catalog/local.properties` 中按同名环境变量配置，环境变量优先。请限制文件访问权限并排除在交付包外。`AI_CONFIG_SECRET` 用于持久化的在线密钥，未指定时沿用 JWT 密钥。旧库先将原加密密钥独立配置，再更换登录签名密钥。
- **默认环境**需设置 `JWT_SECRET`，使用至少 32 个 UTF-8 字节的随机密钥。多实例使用同一密钥。普通登录默认 24 小时，记住登录默认 7 天，可用 `JWT_EXPIRATION` 和 `JWT_REMEMBER_EXPIRATION` 调整，单位为毫秒。
- **课程演示**请在 MySQL 8 新建并选中空库，再导入 [device_db.sql](sql/device_db.sql)。快照仅保留 `admin`、`user01`、`reviewer01` 三组演示账号及授权。会话、收藏及版本、上传、纠错、审计和 AI 运行配置表均为空。对外开放前更换演示凭据。
- **初始化脚本** [init.sql](sql/init.sql) 会切换到 `device_db` 并删除同名表。它与课程快照二选一，已有数据的库请勿执行。
- **已有数据库升级**请先停写并备份，在目标库执行[并发版本迁移](sql/add_concurrency_versions.sql)，然后同步更新前后端。新建库使用当前课程快照即可取得这两个版本字段。已有库还需核对[在线协议字段](sql/add_ai_api_protocol.sql)、[知识库文档表](sql/add_ai_knowledge_docs.sql)和[共享知识版本](sql/add_ai_knowledge_revision.sql)，缺失时执行对应增量脚本。
- **后端测试**先按[交付清单第 4 节](docs/服务器端交付与测试清单.md)准备独立的 MySQL 和 Redis，注入测试库账号和密码。进入 `backend` 后运行 `./mvnw test`，Windows 使用 `.\mvnw.cmd test`。

## 前端回归测试

在 `frontend/` 使用 Node.js 22 和 Python 3.12，首次准备环境后运行以下命令。

```sh
npm ci
python -m pip install -r tests/requirements.txt
python -m playwright install chromium
npm test
npm run build
```

重复回归只需运行 `npm test`。已有兼容 Chromium 时可设置环境变量 `CHROMIUM_PATH` 指向浏览器可执行文件并跳过浏览器下载。测试使用临时 Vite 服务、无头浏览器和模拟 API，覆盖草稿保存与切页、移动端投稿、后台审校、AI 配置草稿及流式事件。[持续集成](.github/workflows/frontend-regression.yml)在前端发生变更时运行测试与生产构建。
