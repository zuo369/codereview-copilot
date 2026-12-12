package cn.csu.crc.scan;

import cn.csu.crc.scan.model.ScanCreateRequest;
import cn.csu.crc.scan.model.ScanPageView;
import cn.csu.crc.scan.model.ScanReport;
import cn.csu.crc.scan.model.ScanStageEvent;
import cn.csu.crc.scan.model.ScanTaskView;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 内存扫描任务服务（骨架实现）：创建任务 → 提交 {@link ScanGateway} →
 * 订阅 Agent 扫描事件并驱动 {@link ScanTask} 状态机与报告聚合。
 *
 * <p>与真实实现的关系：存储层（MySQL + Redis）由模块 B 接入时替换为持久化实现，
 * 本类状态机、事件回放与报告聚合逻辑保持不变。
 */
public class InMemoryScanService implements ScanService {

    /** 提交 Agent 扫描任务失败（系统错误段 5xxx）。 */
    private static final int SUBMIT_FAILED_CODE = 5002;

    /** 分页参数上限（pageSize；page 下限在 listScans 校验）。 */
    private static final int MAX_PAGE_SIZE = 100;

    private final Map<String, ScanTask> tasks = new ConcurrentHashMap<>();

    private final ScanGateway gateway;

    public InMemoryScanService(ScanGateway gateway) {
        this.gateway = gateway;
    }

    @Override
    public ScanTaskView createScan(ScanCreateRequest request) {
        ScanTask task = new ScanTask(newScanId(), request);
        tasks.put(task.scanId(), task);
        try {
            String agentScanId = gateway.submitScan(request);
            gateway.subscribeEvents(agentScanId, bridgeTo(task));
        } catch (RuntimeException e) {
            task.fail(SUBMIT_FAILED_CODE, "提交扫描任务失败：" + e.getMessage());
        }
        return task.view();
    }

    @Override
    public ScanPageView listScans(int page, int pageSize) {
        if (page < 1) {
            throw new IllegalArgumentException("page 须 >= 1");
        }
        if (pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("pageSize 须在 1~" + MAX_PAGE_SIZE + " 之间");
        }
        List<ScanTask> ordered = new ArrayList<>(tasks.values());
        ordered.sort(Comparator.comparingLong(ScanTask::createdAt).reversed());
        long offset = (long) (page - 1) * pageSize;
        int from = (int) Math.min(offset, ordered.size());
        int to = Math.min(from + pageSize, ordered.size());
        List<ScanTaskView> list = ordered.subList(from, to).stream()
                .map(ScanTask::view)
                .toList();
        return new ScanPageView(list, ordered.size(), page, pageSize);
    }

    @Override
    public ScanTaskView getTask(String scanId) {
        return requireTask(scanId).view();
    }

    @Override
    public void subscribe(String scanId, ScanEventListener listener) {
        requireTask(scanId).subscribe(listener);
    }

    private ScanTask requireTask(String scanId) {
        ScanTask task = tasks.get(scanId);
        if (task == null) {
            throw new ScanNotFoundException(scanId);
        }
        return task;
    }

    /**
     * 把 Agent 扫描网关事件桥接到任务状态机。
     *
     * <p>容错约定：未知阶段名忽略（向前兼容）；非法迁移（如 Agent 回放 {@code QUEUED}，
     * 而任务本地已处于 QUEUED）按迟到/重复事件幂等忽略，不中断事件流。
     */
    private static ScanEventListener bridgeTo(ScanTask task) {
        return new ScanEventListener() {
            @Override
            public void onStage(ScanStageEvent event) {
                ScanStatus next;
                try {
                    next = ScanStatus.valueOf(event.stage());
                } catch (IllegalArgumentException ignored) {
                    return;
                }
                try {
                    task.advance(next, event.progress(), event.detail());
                } catch (IllegalStateException ignored) {
                    // 迟到/重复阶段事件（Agent 流从 QUEUED 开始回放）：幂等忽略
                }
            }

            @Override
            public void onDone(ScanReport report) {
                task.complete(report != null ? report : ScanReportAggregator.aggregate(java.util.List.of()));
            }

            @Override
            public void onError(int code, String message) {
                task.fail(code, message);
            }
        };
    }

    private static String newScanId() {
        return UUID.randomUUID().toString().replace("-", "");
    }
}
