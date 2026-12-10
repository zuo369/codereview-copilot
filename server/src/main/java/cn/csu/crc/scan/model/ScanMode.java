package cn.csu.crc.scan.model;

/**
 * 扫描模式（说明书 5.2：创建扫描任务时指定增量或全量）。
 */
public enum ScanMode {

    /** 增量扫描：仅评审与最近一次提交的差异部分。 */
    INCREMENTAL,

    /** 全量扫描：评审仓库全部源码。 */
    FULL
}
