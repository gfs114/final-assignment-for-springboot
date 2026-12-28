package com.example.backend.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.example.backend.common.PageVO;
import com.example.backend.dto.DevicePageQueryDTO;
import com.example.backend.dto.DeviceSaveDTO;
import com.example.backend.entity.Device;
import com.example.backend.vo.CategoryStatVO;
import com.example.backend.vo.CompareVO;
import com.example.backend.vo.DeviceBriefVO;
import com.example.backend.vo.DeviceDetailVO;

import java.util.List;

/** 设备目录查询、热门榜、多机对比、后台维护及关联缓存刷新服务接口。 */
public interface DeviceService extends IService<Device> {

    List<CategoryStatVO> getCategoryStats();

    /** 直接查询数据库，供缓存不可用时的管理概览使用。 */
    List<CategoryStatVO> queryCategoryStats();

    record HotDeviceItem(DeviceBriefVO device, long heatScore, boolean realHeat) {
    }

    PageVO<DeviceBriefVO> pageDevices(DevicePageQueryDTO query);

    /** 专供前台 AI 导购检索使用，额外纳入 specs 规格文本匹配处理器等硬件关键词。 */
    PageVO<DeviceBriefVO> searchDevicesForAi(DevicePageQueryDTO query);

    List<DeviceBriefVO> getHotDevices(String category, int limit);

    /** 返回热门机型并标注每条记录来自真实 Redis 热度榜还是发布时间补齐，供 AI 如实表述。 */
    List<HotDeviceItem> getHotDevicesWithSource(String category, int limit);

    DeviceDetailVO getDetailBySlug(String slug);

    DeviceDetailVO getDetailById(Long id);

    /** 后台编辑需要数据库中的最新值，读取时不累计设备热度。 */
    DeviceDetailVO getAdminDetailById(Long id);

    /** 按首次出现的顺序对比两至四台同品类设备，全部校验通过后才计入热度。 */
    CompareVO compareDevices(String idsParam);

    /** 支持按需携带完整官方/参考 detailSpecs 的多机对比接口。 */
    CompareVO compareDevices(String idsParam, boolean includeDetail);

    DeviceDetailVO createDevice(DeviceSaveDTO dto);

    /** 配置列表未传时保留现有报价配置，传入空列表时删除全部配置。 */
    DeviceDetailVO updateDevice(Long id, DeviceSaveDTO dto);

    void deleteDevice(Long id);

    int batchDeleteDevices(List<Long> ids);

    DeviceBriefVO toBriefVO(Device device);

    void evictDeviceDetailCacheById(Long id);

    /** 关联推荐也包含设备信息，纠错后须一并刷新。 */
    void evictDeviceCachesAfterCommit();

    /** 只撤销当前用户在本轮榜单中实际贡献的收藏分，版本来自已提交的收藏变更。 */
    void syncFavoriteHeatAfterCommit(Long deviceId, String category, Long userId, long version, boolean added);

}
