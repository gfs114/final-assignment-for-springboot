package com.example.backend.service;

import com.example.backend.common.PageVO;
import com.example.backend.dto.AdminKnowledgeDocQueryDTO;
import com.example.backend.dto.AdminKnowledgeDocSaveDTO;
import com.example.backend.dto.AdminKnowledgeSearchDTO;
import com.example.backend.vo.AdminKnowledgeDocVO;
import com.example.backend.vo.AdminKnowledgeSearchVO;
import com.example.backend.vo.AdminKnowledgeSummaryVO;
import com.example.backend.vo.AiRagRebuildVO;
import org.springframework.web.multipart.MultipartFile;

/** 后台知识库管理服务：负责自定义知识文档维护、文件导入、索引状态汇总与召回调试。 */
public interface AdminKnowledgeService {

    AdminKnowledgeSummaryVO getSummary();

    PageVO<AdminKnowledgeDocVO> pageDocs(AdminKnowledgeDocQueryDTO query);

    AdminKnowledgeDocVO getDocDetail(Long id);

    AdminKnowledgeDocVO createDoc(AdminKnowledgeDocSaveDTO dto);

    AdminKnowledgeDocVO updateDoc(Long id, AdminKnowledgeDocSaveDTO dto);

    AdminKnowledgeDocVO importDoc(MultipartFile file, String category, String title, String tags, Boolean enabled);

    AdminKnowledgeDocVO toggleEnabled(Long id, boolean enabled);

    void deleteDoc(Long id);

    AdminKnowledgeSearchVO testSearch(AdminKnowledgeSearchDTO dto);

    AiRagRebuildVO rebuildIndex();

}
