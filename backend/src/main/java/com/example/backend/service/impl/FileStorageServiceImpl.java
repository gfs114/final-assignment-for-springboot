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
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/** 上传图片按日期分目录保存，数据库记录上传人、磁盘位置和对外访问路径。 */
@Slf4j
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
    @Transactional(rollbackFor = Exception.class)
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
        String sanitizedOriginal;
        try {
            Path name = Paths.get(originalFilename).getFileName();
            if (name == null || name.toString().length() > 255) {
                throw new BusinessException(400, "文件名无效或超过 255 个字符");
            }
            sanitizedOriginal = name.toString();
        } catch (InvalidPathException ex) {
            throw new BusinessException(400, "非法文件名");
        }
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

        // 原文件名只保留在文件信息中，磁盘路径由服务端生成，避免同名文件相互覆盖。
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

        // 先确认上传人，避免登录失效后仍在磁盘上写入文件。
        User current = userService.getCurrentUser();
        // 文件系统不参与数据库事务，写入前登记补偿，外层事务回滚时也能清理文件。
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK) {
                    try {
                        Files.deleteIfExists(targetFile);
                    } catch (IOException | SecurityException ex) {
                        log.error("回滚上传时清理文件失败：{}", targetFile, ex);
                    }
                }
            }
        });
        try {
            Files.createDirectories(targetDir);
            file.transferTo(targetFile.toFile());
        } catch (IOException | IllegalStateException | SecurityException ex) {
            log.error("上传文件写入失败：{}", targetFile, ex);
            throw new BusinessException(500, "文件保存失败，请稍后重试");
        }

        String relativeUrl = "/uploads/" + dateDir + "/" + storedName;
        FileInfo info = new FileInfo();
        info.setOriginalName(sanitizedOriginal);
        info.setStoredName(storedName);
        info.setRelativeUrl(relativeUrl);
        info.setFilePath(targetFile.toString());
        info.setFileSize(file.getSize());
        info.setContentType(file.getContentType());
        info.setUploaderId(current.getId());

        // 保存返回 false 时也要触发回滚，让已写入的文件随事务一起清理。
        if (!save(info)) {
            throw new BusinessException(500, "文件信息保存失败，请稍后重试");
        }

        return new FileUploadVO(info.getId(), info.getOriginalName(), info.getRelativeUrl(), info.getFileSize());
    }

}
