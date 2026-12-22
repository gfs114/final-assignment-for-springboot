package com.example.backend.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.nio.file.Path;
import java.nio.file.Paths;

/** 分别映射预置图片与上传目录，部署时可更换磁盘位置并沿用已有资源地址。 */
@Configuration
public class WebMvcConfig implements WebMvcConfigurer {

    @Value("${app.storage.images-path:storage/images}")
    private String imagesPath;

    @Value("${app.storage.uploads-path:storage/uploads}")
    private String uploadsPath;

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        String imagesLocation = toFileLocation(imagesPath);
        String uploadsLocation = toFileLocation(uploadsPath);
        registry.addResourceHandler("/images/**").addResourceLocations(imagesLocation);
        registry.addResourceHandler("/uploads/**").addResourceLocations(uploadsLocation);
    }

    private String toFileLocation(String rawPath) {
        Path path = Paths.get(rawPath).toAbsolutePath().normalize();
        String uri = path.toUri().toString();
        // 保留末尾斜杠，确保相对资源路径从目录下解析。
        return uri.endsWith("/") ? uri : uri + "/";
    }

}
