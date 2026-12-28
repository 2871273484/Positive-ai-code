package com.xr.positiveaicode.mq;

import cn.hutool.json.JSONUtil;
import com.xr.positiveaicode.model.dto.codegen.CodeGenTaskMessage;
import com.xr.positiveaicode.model.entity.CodeGenTask;
import com.xr.positiveaicode.model.enums.CodeGenTaskStatusEnum;
import com.xr.positiveaicode.service.CodeGenTaskService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

/**
 * 重试耗尽后把任务标为失败，避免前端一直排队
 */
@Component
@Slf4j
@RocketMQMessageListener(
        topic = "%DLQ%${code.gen.consumer-group:codegen-worker}",
        consumerGroup = "${code.gen.consumer-group:codegen-worker}-dlq"
)
public class CodeGenTaskDlqListener implements RocketMQListener<String> {

    @Resource
    private CodeGenTaskService codeGenTaskService;

    @Override
    public void onMessage(String message) {
        CodeGenTaskMessage taskMessage = JSONUtil.toBean(message, CodeGenTaskMessage.class);
        if (taskMessage == null || taskMessage.getTaskId() == null) {
            return;
        }
        CodeGenTask task = codeGenTaskService.getById(taskMessage.getTaskId());
        if (task == null || CodeGenTaskStatusEnum.DONE.getValue().equals(task.getStatus())) {
            return;
        }
        log.error("生成任务进入死信, taskId={}", taskMessage.getTaskId());
        codeGenTaskService.markFailed(taskMessage.getTaskId(), "生成失败，请稍后重试");
    }
}
