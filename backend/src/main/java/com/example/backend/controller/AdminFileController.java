package com.example.backend.controller;

import com.example.backend.common.JsonResult;
import com.example.backend.service.FileStorageService;
import com.example.backend.vo.FileUploadVO;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** 管理员通过表单上传图片，后续编辑业务记录时使用返回的访问地址。 */
@RestController
@RequestMapping("/api/admin/files")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class AdminFileController {

    private final FileStorageService fileStorageService;

    @PostMapping("/upload")
    public JsonResult<FileUploadVO> upload(@RequestParam("file") MultipartFile file) {
        return JsonResult.success("上传成功", fileStorageService.upload(file));
    }

}
