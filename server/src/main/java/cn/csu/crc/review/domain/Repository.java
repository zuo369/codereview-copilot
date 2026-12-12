package cn.csu.crc.review.domain;

import lombok.Data;

/**
 * 受管仓库实体，对应表 {@code repository}。
 */
@Data
public class Repository {

    private Long id;

    private Long userId;

    private String name;

    /** 远端地址（HTTPS/SSH），插件未关联远端时可为空 */
    private String remoteUrl;

    private String defaultBranch;
}
