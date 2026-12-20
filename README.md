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
│   └── init.sql                        
└── docs/
    ├── apifox-openapi.json               
    └── 数据库设计文档.md
```

## 环境配置与初始化提示

- **Java 与构建工具**：后端使用 Java 25 LTS；可通过仓库自带的 Maven Wrapper 构建，`cd backend && ./mvnw clean test`（Windows 可使用 `mvnw.cmd`）。

- **环境变量覆盖默认凭据**：`backend/src/main/resources/application.yml` 中的数据库连接与 JWT 密钥默认值仅用于本地快速启动，交付或非本地部署前请通过环境变量显式配置 `DB_HOST`、`DB_PORT`、`DB_NAME`、`DB_USERNAME`、`DB_PASSWORD`、`REDIS_HOST`、`REDIS_PASSWORD`、`JWT_SECRET`、`JWT_EXPIRATION`（默认 24 小时）与 `JWT_REMEMBER_EXPIRATION`（默认 7 天）。
- **初始化脚本安全提示**：`sql/init.sql` 顶部包含 `USE device_db` 与 `DROP TABLE IF EXISTS` 重建语句，仅用于首次空库初始化；已有数据的环境或独立测试库（`device_db_test`）请勿直接重复执行。

