package com.example.backend.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.example.backend.entity.FileInfo;
import com.example.backend.vo.FileUploadVO;
import org.springframework.web.multipart.MultipartFile;

public interface FileStorageService extends IService<FileInfo> {

    /** 返回可引用的图片地址，所属事务回滚时清理本次上传的文件。 */
    FileUploadVO upload(MultipartFile file);

}
