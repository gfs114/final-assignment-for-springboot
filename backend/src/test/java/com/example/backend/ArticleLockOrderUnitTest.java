package com.example.backend;

import com.example.backend.dto.ArticleReviewDTO;
import com.example.backend.entity.Article;
import com.example.backend.entity.Device;
import com.example.backend.entity.User;
import com.example.backend.exception.BusinessException;
import com.example.backend.mapper.ArticleMapper;
import com.example.backend.mapper.DeviceMapper;
import com.example.backend.service.UserService;
import com.example.backend.service.impl.ArticleServiceImpl;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

/** 模拟读取快照后、获取文章锁前，其他事务更改关联设备的情况。 */
class ArticleLockOrderUnitTest {

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void submitAndApproveRejectDeviceChangesWithoutReversingLocks(boolean review) {
        DeviceMapper devices = mock(DeviceMapper.class);
        ArticleMapper articles = mock(ArticleMapper.class);
        UserService users = mock(UserService.class);
        ArticleServiceImpl service = new ArticleServiceImpl(devices, null, users, null, null, null);
        ReflectionTestUtils.setField(service, "baseMapper", articles);
        User current = new User();
        current.setId(review ? 2L : 1L);
        when(users.getCurrentUser()).thenReturn(current);
        int status = review ? Article.STATUS_PENDING : Article.STATUS_DRAFT;
        when(articles.selectById(10L)).thenReturn(article(status, 101L));
        when(devices.lockActiveById(101L)).thenReturn(new Device());
        when(articles.lockActiveById(10L)).thenReturn(article(status, 102L));
        ArticleReviewDTO dto = new ArticleReviewDTO();
        dto.setApproved(true);
        BusinessException failure = assertThrows(BusinessException.class, () -> {
            if (review) service.reviewArticle(10L, dto);
            else service.submitCreatorArticle(10L);
        });
        assertEquals(409, failure.getErrorCode());
        var order = inOrder(articles, devices);
        order.verify(articles).selectById(10L);
        order.verify(devices).lockActiveById(101L);
        order.verify(articles).lockActiveById(10L);
        verifyNoMoreInteractions(articles, devices);
    }

    private Article article(int status, long deviceId) {
        Article article = new Article();
        article.setId(10L);
        article.setAuthorId(1L);
        article.setStatus(status);
        article.setRelatedDeviceId(deviceId);
        return article;
    }
}
