package com.example.backend.service.impl;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.example.backend.entity.FileInfo;
import com.example.backend.entity.User;
import com.example.backend.exception.BusinessException;
import com.example.backend.mapper.FileInfoMapper;
import com.example.backend.service.FileStorageService;
import com.example.backend.service.UserService;
import com.example.backend.vo.FileUploadVO;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class FileStorageServiceImpl extends ServiceImpl<FileInfoMapper, FileInfo> implements FileStorageService {

    private static final long MAX_FILE_SIZE = 10L * 1024L * 1024L;
    private static final Set<String> ALLOWED_EXTENSIONS = Set.of("jpg", "jpeg", "png", "webp", "svg");
    private static final DateTimeFormatter DATE_DIR_FORMATTER = DateTimeFormatter.ofPattern("yyyy/MM/dd");

    private final UserService userService;

    @Value("${app.storage.uploads-path:storage/uploads}")
    private String uploadsPath;

    @Override
    public FileUploadVO upload(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(400, "上传文件不能为空");
        }
        if (file.getSize() > MAX_FILE_SIZE) {
            throw new BusinessException(400, "上传文件大小不能超过 10MB");
        }
        String originalFilename = file.getOriginalFilename();
        if (originalFilename == null || originalFilename.isBlank()) {
            throw new BusinessException(400, "文件名不能为空");
        }
        String sanitizedOriginal = Paths.get(originalFilename).getFileName().toString();
        if (sanitizedOriginal.contains("..")) {
            throw new BusinessException(400, "非法文件名");
        }
        int dotIndex = sanitizedOriginal.lastIndexOf('.');
        if (dotIndex <= 0 || dotIndex == sanitizedOriginal.length() - 1) {
            throw new BusinessException(400, "文件缺少合法扩展名");
        }
        String extension = sanitizedOriginal.substring(dotIndex + 1).toLowerCase(Locale.ROOT);
        if (!ALLOWED_EXTENSIONS.contains(extension)) {
            throw new BusinessException(400, "仅支持 jpg、jpeg、png、webp、svg 图片格式");
        }

        String storedName = UUID.randomUUID().toString().replace("-", "") + "_" + System.currentTimeMillis() + "." + extension;
        String dateDir = LocalDate.now().format(DATE_DIR_FORMATTER);
        Path rootDir = Paths.get(uploadsPath).toAbsolutePath().normalize();
        Path targetDir = rootDir.resolve(dateDir).normalize();
        if (!targetDir.startsWith(rootDir)) {
            throw new BusinessException(400, "非法上传路径");
        }
        Path targetFile = targetDir.resolve(storedName).normalize();
        if (!targetFile.startsWith(targetDir)) {
            throw new BusinessException(400, "非法目标文件路径");
        }

        try {
            Files.createDirectories(targetDir);
            file.transferTo(targetFile.toFile());
        } catch (IOException ex) {
            throw new BusinessException(500, "文件保存失败: " + ex.getMessage());
        }

        String relativeUrl = "/uploads/" + dateDir + "/" + storedName;
        User current = userService.getCurrentUser();
        FileInfo info = new FileInfo();
        info.setOriginalName(sanitizedOriginal);
        info.setStoredName(storedName);
        info.setRelativeUrl(relativeUrl);
        info.setFilePath(targetFile.toString());
        info.setFileSize(file.getSize());
        info.setContentType(file.getContentType());
        info.setUploaderId(current.getId());

        try {
            save(info);
        } catch (Exception ex) {
            try {
                Files.deleteIfExists(targetFile);
            } catch (IOException ignored) {
            }
            throw ex;
        }

        return new FileUploadVO(info.getId(), info.getOriginalName(), info.getRelativeUrl(), info.getFileSize());
    }

}
