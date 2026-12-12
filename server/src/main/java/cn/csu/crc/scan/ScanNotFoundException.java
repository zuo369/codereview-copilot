package cn.csu.crc.scan;

/**
 * 任务不存在（契约错误码 3001），REST 层映射为 HTTP 404。
 */
public class ScanNotFoundException extends RuntimeException {

    public static final int CODE = 3001;

    public ScanNotFoundException(String scanId) {
        super("扫描任务不存在：" + scanId);
    }
}
