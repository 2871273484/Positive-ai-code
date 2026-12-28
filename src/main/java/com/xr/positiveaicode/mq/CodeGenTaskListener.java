package com.xr.positiveaicode.mq;

import cn.hutool.json.JSONUtil;
import com.xr.positiveaicode.exception.BusinessException;
import com.xr.positiveaicode.model.dto.codegen.CodeGenTaskMessage;
import com.xr.positiveaicode.service.CodeGenTaskService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.spring.annotation.ConsumeMode;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

/**
 * 按应用顺序消费生成任务。真正并发由 consumer-concurrency 限制。
 */
@Component
@Slf4j
@RocketMQMessageListener(
        topic = "${code.gen.topic:codegen-task}",
        consumerGroup = "${code.gen.consumer-group:codegen-worker}",
        consumeMode = ConsumeMode.ORDERLY,
        consumeThreadNumber = 8, // 与 code.gen.consumer-concurrency 默认值一致；线程数需写在注解上
        consumeTimeout = 25, // 分钟，需覆盖 20 分钟生成上限
        maxReconsumeTimes = 3
)
public class CodeGenTaskListener implements RocketMQListener<String> {

    @Resource
    private CodeGenTaskService codeGenTaskService;

    @Override
    public void onMessage(String message) {
        CodeGenTaskMessage taskMessage = JSONUtil.toBean(message, CodeGenTaskMessage.class);
        log.info("收到生成任务, taskId={}, type={}", taskMessage.getTaskId(), taskMessage.getTaskType());
        try {
            codeGenTaskService.consumeTask(taskMessage);
        } catch (BusinessException e) {
            // 锁冲突、中断等可恢复错误交给 RocketMQ 重试
            if (e.getMessage() != null && (e.getMessage().contains("稍后重试") || e.getMessage().contains("被中断"))) {
                throw e;
            }
            log.error("生成任务业务失败, taskId={}: {}", taskMessage.getTaskId(), e.getMessage());
            codeGenTaskService.markFailed(taskMessage.getTaskId(), e.getMessage());
        } catch (Exception e) {
            log.error("生成任务执行失败, taskId={}", taskMessage.getTaskId(), e);
            throw e;
        }
    }
}
