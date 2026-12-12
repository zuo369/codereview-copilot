/**
 * 用量模块（模块 B）：模型调用用量与成本统计、按日聚合、预算熔断。
 *
 * <p>数据库表 {@code usage_daily}，对外接口 {@code GET /api/v1/usage/summary}；
 * 数据来源为 gateway 模块上报的 token 与费用。</p>
 */
package cn.csu.crc.usage;
