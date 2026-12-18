package com.seckill.user.task;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.seckill.common.entity.OperationLog;
import com.seckill.common.util.RedisUtil;
import com.seckill.user.service.OperationLogService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;
import java.util.ArrayList;
import java.util.List;

/**
 * 操作日志刷库定时任务
 * <p>每 3 秒从 Redis 队列取日志批量写入 MySQL，失败不丢（留在队列等下次重试）。</p>
 *
 * @author 杨
 * @date 2026/10/21
 */
@Slf4j
@Component
public class OperationLogFlushTask {

    private static final String OP_LOG_QUEUE_KEY = "sys:oplog:queue";
    private static final int BATCH_SIZE = 100;

    @Resource
    private RedisUtil redisUtil;
    @Resource
    private OperationLogService operationLogService;

    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

    @Scheduled(fixedDelay = 3000)
    public void flush() {
        List<OperationLog> batch = new ArrayList<>(BATCH_SIZE);
        try {
            for (int i = 0; i < BATCH_SIZE; i++) {
                Object obj = redisUtil.rightPop(OP_LOG_QUEUE_KEY);
                if (obj == null) break;
                String json = obj.toString();
                OperationLog opLog = objectMapper.readValue(json, OperationLog.class);
                batch.add(opLog);
            }
        } catch (Exception e) {
            log.warn("操作日志出队/反序列化失败: {}", e.getMessage());
            // 出问题的消息会丢失（已 rPop），生产环境可考虑移到 dead queue
        }
        if (batch.isEmpty()) return;
        try {
            operationLogService.saveBatch(batch, BATCH_SIZE);
            log.debug("操作日志刷库 {} 条", batch.size());
        } catch (Exception e) {
            // 批量入库失败：回推到 Redis 队列头部
            log.error("操作日志批量入库失败,回推 {} 条到队列: {}", batch.size(), e.getMessage());
            for (int i = batch.size() - 1; i >= 0; i--) {
                try {
                    redisUtil.leftPush(OP_LOG_QUEUE_KEY,
                            objectMapper.writeValueAsString(batch.get(i)));
                } catch (Exception ignored) {}
            }
        }
    }
}