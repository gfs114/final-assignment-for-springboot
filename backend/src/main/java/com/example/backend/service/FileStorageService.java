package com.example.backend.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.example.backend.entity.FileInfo;
import com.example.backend.vo.FileUploadVO;
import org.springframework.web.multipart.MultipartFile;

public interface FileStorageService extends IService<FileInfo> {

    FileUploadVO upload(MultipartFile file);

}
