# Final Assignment for Spring Boot

基于 **Spring Boot 4 + Vue 3 + MyBatis-Plus + Spring Security JWT + Redis** 构建的前后端分离数码硬件图鉴、项目结构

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
│   ├── package.json
│   ├── vite.config.js                   
│   └── src/
│       ├── api/                         
│       ├── components/                   
│       ├── router/                       
│       ├── utils/                        
│       └── views/                        
├── sql/
│   ├── add_device_corrections.sql
│   ├── device_db.sql
│   └── init.sql
└── docs/
    ├── apifox-openapi.json               
    └── 数据库设计文档.md
```

## 参数纠错

已有数据库先备份并选中目标库，再执行 [增量脚本](sql/add_device_corrections.sql)。全新安装使用下方任一初始化方案即可。

登录后从设备详情的「规格参数」进入「参数纠错」。每张工单提交一个字段和依据。在「我的 → 我的纠错」查看进度或撤回待审核工单。其他管理员在「审核中心」核对原值、建议值和依据，通过后自动更新设备，驳回时必须填写理由。两种审核结果都可在「审计日志」查看。

## 环境配置与初始化提示

后端使用 Java 17。启动前设置 `DB_USERNAME` 和 `DB_PASSWORD`。MySQL 默认连接本机 3306 端口的 `device_db`，可通过 `DB_HOST`、`DB_PORT`、`DB_NAME` 调整。Redis 可配置 `REDIS_HOST`、`REDIS_PORT`、`REDIS_PASSWORD` 和 `REDIS_DB`。

- **默认环境**需设置 `JWT_SECRET`，使用至少 32 个 UTF-8 字节的随机密钥。多实例使用同一密钥。普通登录默认 24 小时，记住登录默认 7 天，可用 `JWT_EXPIRATION` 和 `JWT_REMEMBER_EXPIRATION` 调整，单位为毫秒。
- **本地开发**可设置 `SPRING_PROFILES_ACTIVE=dev`。未提供 `JWT_SECRET` 时，应用每次启动会生成临时密钥，重启后需重新登录。
- **课程演示**请在 MySQL 8 新建并选中空库，再导入 [device_db.sql](sql/device_db.sql)。快照只保留两组演示账号和授权，不含真实用户、会话、收藏和上传记录。对外开放前更换演示凭据。
- **初始化脚本** [init.sql](sql/init.sql) 会切换到 `device_db` 并删除同名表。它与课程快照二选一，已有数据的库请勿执行。
- **后端测试**先按[交付清单第 4 节](docs/服务器端交付与测试清单.md)准备独立的 MySQL 和 Redis，注入测试库账号和密码。进入 `backend` 后运行 `./mvnw test`，Windows 使用 `.\mvnw.cmd test`。

