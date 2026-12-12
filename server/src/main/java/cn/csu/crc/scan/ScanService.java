package cn.csu.crc.scan;

import cn.csu.crc.scan.model.ScanCreateRequest;
import cn.csu.crc.scan.model.ScanPageView;
import cn.csu.crc.scan.model.ScanTaskView;

/**
 * 扫描任务服务（模块 C 的 scan 模块对外能力，说明书面板 {@code /api/v1/scans}）。
 *
 * <p>骨架实现 {@link InMemoryScanService} 用内存存储跑通全链路；
 * 持久化（扫描任务表 + Redis 任务态）由模块 B 在 B2-7 / 数据库迁移时接入。
 */
public interface ScanService {

    /**
     * 创建扫描任务：立即返回任务视图（QUEUED），扫描经 {@link ScanGateway}
     * 在后台异步推进，事件通过 {@link #subscribe} 推送。
     */
    ScanTaskView createScan(ScanCreateRequest request);

    /**
     * 分页查询扫描任务（按创建时间倒序，前端列表页用）。
     *
     * @throws IllegalArgumentException page 或 pageSize 越界（400 / 2001）
     */
    ScanPageView listScans(int page, int pageSize);

    /**
     * 查询任务进度与报告摘要。
     *
     * @throws ScanNotFoundException 任务不存在（错误码 3001）
     */
    ScanTaskView getTask(String scanId);

    /**
     * 订阅任务事件：先回放历史事件，再接收实时事件（SSE 端点使用）。
     *
     * @throws ScanNotFoundException 任务不存在（错误码 3001）
     */
    void subscribe(String scanId, ScanEventListener listener);
}
