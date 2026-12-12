/**
 * 评审模块（模块 B）：评审任务生命周期、findings 落库、SSE 事件转发。
 *
 * <p>面向 {@code gateway} 模块的 {@code AgentGateway} 接口编程（实现由模块 C 提供），
 * 联调前使用模块 C 的 mock 实现；数据库表 {@code review_task}、{@code review_finding}。</p>
 */
package cn.csu.crc.review;
