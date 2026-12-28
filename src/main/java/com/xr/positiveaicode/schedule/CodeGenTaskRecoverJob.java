package com.xr.positiveaicode.schedule;

import com.xr.positiveaicode.service.CodeGenTaskService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 补偿丢失消息、回收卡住任务，并打印积压情况
 */
@Component
@Slf4j
public class CodeGenTaskRecoverJob {

    @Resource
    private CodeGenTaskService codeGenTaskService;

    @Scheduled(fixedDelayString = "${code.gen.recover-interval-ms:10000}")
    public void recoverUnfinishedTasks() {
        try {
            codeGenTaskService.recoverUnfinishedTasks();
        } catch (Exception e) {
            log.error("生成任务补偿失败", e);
        }
    }
}
