package com.example.backend.controller;

import com.example.backend.common.JsonResult;
import com.example.backend.exception.BusinessException;
import com.example.backend.service.FileStorageService;
import com.example.backend.vo.FileUploadVO;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.Locale;
import java.util.Set;

/**
 * 创作者封面与配图上传接口：仅允许静态位图格式（禁止 SVG 避免用户侧脚本注入），复用统一文件存储服务落盘并登记上传人。
 */
@RestController
@RequestMapping("/api/creator/files")
@RequiredArgsConstructor
public class CreatorFileController {

    private static final Set<String> CREATOR_ALLOWED_EXT = Set.of("jpg", "jpeg", "png", "webp");

    private final FileStorageService fileStorageService;

    @PostMapping("/upload")
    public JsonResult<FileUploadVO> upload(@RequestParam("file") MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(400, "上传图片不能为空");
        }
        String name = file.getOriginalFilename();
        int dot = name == null ? -1 : name.lastIndexOf('.');
        String ext = (dot > 0 && dot < name.length() - 1)
                ? name.substring(dot + 1).toLowerCase(Locale.ROOT)
                : "";
        if (!CREATOR_ALLOWED_EXT.contains(ext)) {
            throw new BusinessException(400, "创作中心仅支持 jpg、jpeg、png、webp 格式图片");
        }
        return JsonResult.success("上传成功", fileStorageService.upload(file));
    }

}
