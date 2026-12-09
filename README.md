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
│   ├──init.sql                        
└── docs/
    └── apifox-openapi.json               
```

