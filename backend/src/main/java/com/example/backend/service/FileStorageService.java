package com.example.backend.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.example.backend.entity.FileInfo;
import com.example.backend.vo.FileUploadVO;
import org.springframework.web.multipart.MultipartFile;

/** 图片文件校验、本地落盘存储与元数据记录服务接口。 */
public interface FileStorageService extends IService<FileInfo> {

    /** 返回可引用的图片地址，所属事务回滚时清理本次上传的文件。 */
    FileUploadVO upload(MultipartFile file);

}
