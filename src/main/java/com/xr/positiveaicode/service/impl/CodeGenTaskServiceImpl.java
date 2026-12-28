package com.xr.positiveaicode.service.impl;

import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONUtil;
import com.mybatisflex.core.query.QueryWrapper;
import com.mybatisflex.spring.service.impl.ServiceImpl;
import com.xr.positiveaicode.exception.BusinessException;
import com.xr.positiveaicode.exception.ErrorCode;
import com.xr.positiveaicode.exception.ThrowUtils;
import com.xr.positiveaicode.mapper.CodeGenTaskMapper;
import com.xr.positiveaicode.model.dto.app.AppAddRequest;
import com.xr.positiveaicode.model.dto.app.ChatGenRequest;
import com.xr.positiveaicode.model.dto.codegen.CodeGenTaskMessage;
import com.xr.positiveaicode.model.entity.App;
import com.xr.positiveaicode.model.entity.ChatHistory;
import com.xr.positiveaicode.model.entity.CodeGenTask;
import com.xr.positiveaicode.model.entity.User;
import com.xr.positiveaicode.model.enums.ChatHistoryMessageTypeEnum;
import com.xr.positiveaicode.model.enums.CodeGenTaskStatusEnum;
import com.xr.positiveaicode.model.enums.CodeGenTaskTypeEnum;
import com.xr.positiveaicode.model.vo.CodeGenTaskVO;
import com.xr.positiveaicode.service.AppService;
import com.xr.positiveaicode.service.ChatHistoryService;
import com.xr.positiveaicode.service.CodeGenTaskService;
import com.xr.positiveaicode.service.UserService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.client.producer.SendResult;
import org.apache.rocketmq.client.producer.SendStatus;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.TimeUnit;

@Service
@Slf4j
public class CodeGenTaskServiceImpl extends ServiceImpl<CodeGenTaskMapper, CodeGenTask> implements CodeGenTaskService {

    @Value("${code.gen.topic:codegen-task}")
    private String topic;

    @Value("${code.gen.max-pending:1000000}")
    private long maxPending;

    @Value("${code.gen.backlog-warn-pending:1000}")
    private long backlogWarnPending;

    @Value("${code.gen.resend-after-seconds:15}")
    private int resendAfterSeconds;

    @Value("${code.gen.resend-batch-size:50}")
    private int resendBatchSize;

    @Value("${code.gen.stale-running-minutes:26}")
    private int staleRunningMinutes;

    @Resource
    private RocketMQTemplate rocketMQTemplate;

    @Resource
    private UserService userService;

    @Resource
    @Lazy
    private AppService appService;

    @Resource
    private ChatHistoryService chatHistoryService;

    @Resource
    private RedissonClient redissonClient;

    @Override
    public CodeGenTaskVO submitCreateTask(AppAddRequest appAddRequest, User loginUser) {
        ThrowUtils.throwIf(appAddRequest == null, ErrorCode.PARAMS_ERROR);
        String initPrompt = appAddRequest.getInitPrompt();
        ThrowUtils.throwIf(StrUtil.isBlank(initPrompt), ErrorCode.PARAMS_ERROR, "初始化 prompt 不能为空");
        CodeGenTask inflight = findInflightCreate(loginUser.getId());
        if (inflight != null) {
            log.info("复用进行中的创建任务, taskId={}, userId={}", inflight.getId(), loginUser.getId());
            return toVO(inflight);
        }
        assertPendingCapacity();
        CodeGenTask task = newTask(loginUser.getId(), null, CodeGenTaskTypeEnum.CREATE.getValue(), initPrompt.trim());
        saveAndSend(task);
        return toVO(task);
    }

    @Override
    public CodeGenTaskVO submitGenerateTask(ChatGenRequest chatGenRequest, User loginUser) {
        ThrowUtils.throwIf(chatGenRequest == null, ErrorCode.PARAMS_ERROR);
        Long appId = chatGenRequest.getAppId();
        String message = chatGenRequest.getMessage();
        ThrowUtils.throwIf(appId == null || appId <= 0, ErrorCode.PARAMS_ERROR, "应用ID无效");
        ThrowUtils.throwIf(StrUtil.isBlank(message), ErrorCode.PARAMS_ERROR, "用户消息不能为空");
        App app = appService.getById(appId);
        ThrowUtils.throwIf(app == null, ErrorCode.NOT_FOUND_ERROR, "应用不存在");
        if (!app.getUserId().equals(loginUser.getId())) {
            throw new BusinessException(ErrorCode.NO_AUTH_ERROR, "无权限访问该应用");
        }
        String trimmed = message.trim();
        CodeGenTask inflight = findInflightGenerate(appId, trimmed);
        if (inflight != null) {
            log.info("复用进行中的生成任务, taskId={}, appId={}", inflight.getId(), appId);
            return toVO(inflight);
        }
        assertPendingCapacity();
        CodeGenTask task = newTask(loginUser.getId(), appId, CodeGenTaskTypeEnum.GENERATE.getValue(), trimmed);
        saveAndSend(task);
        return toVO(task);
    }

    @Override
    public CodeGenTaskVO getTaskForUser(Long taskId, User loginUser) {
        ThrowUtils.throwIf(taskId == null || taskId <= 0, ErrorCode.PARAMS_ERROR, "任务 id 无效");
        CodeGenTask task = this.getById(taskId);
        ThrowUtils.throwIf(task == null, ErrorCode.NOT_FOUND_ERROR, "任务不存在");
        if (!task.getUserId().equals(loginUser.getId())) {
            throw new BusinessException(ErrorCode.NO_AUTH_ERROR, "无权限查看该任务");
        }
        return toVO(task);
    }

    @Override
    public void consumeTask(CodeGenTaskMessage taskMessage) {
        ThrowUtils.throwIf(taskMessage == null || taskMessage.getTaskId() == null, ErrorCode.PARAMS_ERROR, "任务消息无效");
        CodeGenTask task = this.getById(taskMessage.getTaskId());
        if (task == null) {
            log.warn("任务不存在，忽略消息, taskId={}", taskMessage.getTaskId());
            return;
        }
        if (isFinished(task.getStatus())) {
            log.info("任务已结束，跳过重复消费, taskId={}, status={}", task.getId(), task.getStatus());
            return;
        }
        User loginUser = userService.getById(task.getUserId());
        if (loginUser == null) {
            markFailed(task.getId(), "用户不存在");
            return;
        }
        if (!claimTask(task)) {
            return;
        }
        task = this.getById(task.getId());
        if (task == null || isFinished(task.getStatus())) {
            return;
        }
        if (CodeGenTaskTypeEnum.CREATE.getValue().equals(task.getTaskType())) {
            consumeCreate(task, loginUser);
            return;
        }
        if (CodeGenTaskTypeEnum.GENERATE.getValue().equals(task.getTaskType())) {
            consumeGenerate(task, loginUser);
            return;
        }
        markFailed(task.getId(), "不支持的任务类型");
    }

    @Override
    public void markFailed(Long taskId, String errorMessage) {
        if (taskId == null) {
            return;
        }
        CodeGenTask update = new CodeGenTask();
        update.setStatus(CodeGenTaskStatusEnum.FAILED.getValue());
        update.setErrorMessage(StrUtil.maxLength(StrUtil.blankToDefault(errorMessage, "任务失败"), 1000));
        this.getMapper().updateByQuery(update, true, QueryWrapper.create()
                .eq("id", taskId)
                .in("status", CodeGenTaskStatusEnum.QUEUED.getValue(), CodeGenTaskStatusEnum.RUNNING.getValue()));
    }

    @Override
    public void recoverUnfinishedTasks() {
        resendStaleQueuedTasks();
        recoverCompletedRunningTasks();
        recoverStaleRunningTasks();
        logBacklog();
    }

    @Override
    public CodeGenTaskVO toVO(CodeGenTask task) {
        if (task == null) {
            return null;
        }
        CodeGenTaskVO vo = new CodeGenTaskVO();
        vo.setTaskId(task.getId() == null ? null : String.valueOf(task.getId()));
        vo.setStatus(task.getStatus());
        vo.setTaskType(task.getTaskType());
        vo.setAppId(task.getAppId() == null ? null : String.valueOf(task.getAppId()));
        vo.setErrorMessage(task.getErrorMessage());
        return vo;
    }

    private CodeGenTask newTask(Long userId, Long appId, String taskType, String message) {
        CodeGenTask task = new CodeGenTask();
        task.setUserId(userId);
        task.setAppId(appId);
        task.setTaskType(taskType);
        task.setStatus(CodeGenTaskStatusEnum.QUEUED.getValue());
        task.setMessage(message);
        return task;
    }

    private void saveAndSend(CodeGenTask task) {
        boolean saved = this.save(task);
        ThrowUtils.throwIf(!saved || task.getId() == null, ErrorCode.OPERATION_ERROR, "创建任务失败");
        try {
            sendTaskMessage(task);
        } catch (Exception e) {
            // 任务已落库，保持 QUEUED，由补偿任务补发，避免先写库后丢消息
            log.error("生成任务首次入队失败，等待补发, taskId={}", task.getId(), e);
        }
    }

    private void sendTaskMessage(CodeGenTask task) {
        CodeGenTaskMessage payload = CodeGenTaskMessage.builder()
                .taskId(task.getId())
                .userId(task.getUserId())
                .appId(task.getAppId())
                .taskType(task.getTaskType())
                .message(task.getMessage())
                .build();
        String hashKey = task.getAppId() != null ? String.valueOf(task.getAppId()) : String.valueOf(task.getUserId());
        SendResult sendResult = rocketMQTemplate.syncSendOrderly(topic, JSONUtil.toJsonStr(payload), hashKey);
        if (sendResult == null || sendResult.getSendStatus() != SendStatus.SEND_OK) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "消息队列发送失败");
        }
        touchTask(task.getId());
        log.info("生成任务已入队, taskId={}, type={}, hashKey={}, msgId={}",
                task.getId(), task.getTaskType(), hashKey, sendResult.getMsgId());
    }

    private void consumeCreate(CodeGenTask task, User loginUser) {
        RLock lock = redissonClient.getLock("codegen:lock:create:" + task.getId());
        boolean locked = false;
        try {
            locked = lock.tryLock(0, 25, TimeUnit.MINUTES);
            if (!locked) {
                throw new BusinessException(ErrorCode.OPERATION_ERROR, "任务正在执行，稍后重试");
            }
            CodeGenTask latest = this.getById(task.getId());
            if (latest == null || isFinished(latest.getStatus())) {
                return;
            }
            if (latest.getAppId() != null && appService.getById(latest.getAppId()) != null) {
                markDone(latest.getId(), latest.getAppId());
                log.info("创建任务已完成，跳过重复创建, taskId={}, appId={}", latest.getId(), latest.getAppId());
                return;
            }
            AppAddRequest request = new AppAddRequest();
            request.setInitPrompt(latest.getMessage());
            Long appId = appService.createApp(request, loginUser);
            persistCreateAppId(latest.getId(), appId);
            markDone(latest.getId(), appId);
            log.info("创建任务完成, taskId={}, appId={}", latest.getId(), appId);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "生成任务被中断");
        } finally {
            if (locked && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    private void consumeGenerate(CodeGenTask task, User loginUser) {
        Long appId = task.getAppId();
        ThrowUtils.throwIf(appId == null || appId <= 0, ErrorCode.PARAMS_ERROR, "生成任务缺少应用 id");
        RLock lock = redissonClient.getLock("codegen:lock:" + appId);
        boolean locked = false;
        try {
            locked = lock.tryLock(0, 25, TimeUnit.MINUTES);
            if (!locked) {
                throw new BusinessException(ErrorCode.OPERATION_ERROR, "该应用正在生成，稍后重试");
            }
            CodeGenTask latest = this.getById(task.getId());
            if (latest == null || isFinished(latest.getStatus())) {
                return;
            }
            if (alreadyGenerated(latest)) {
                markDone(latest.getId(), appId);
                log.info("生成任务已完成，跳过重复生成, taskId={}, appId={}", latest.getId(), appId);
                return;
            }
            boolean persistUserMessage = !userMessageAlreadySaved(latest);
            appService.chatToGenCode(appId, latest.getMessage(), loginUser, persistUserMessage)
                    .blockLast(Duration.ofMinutes(20));
            waitForAiHistory(appId);
            markDone(latest.getId(), appId);
            log.info("生成任务完成, taskId={}, appId={}", latest.getId(), appId);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "生成任务被中断");
        } finally {
            if (locked && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    /**
     * QUEUED 抢占为 RUNNING；已是 RUNNING 视为重投或崩溃恢复，继续执行
     */
    private boolean claimTask(CodeGenTask task) {
        if (CodeGenTaskStatusEnum.RUNNING.getValue().equals(task.getStatus())) {
            return true;
        }
        if (casStatus(task.getId(), CodeGenTaskStatusEnum.QUEUED.getValue(), CodeGenTaskStatusEnum.RUNNING.getValue())) {
            return true;
        }
        CodeGenTask latest = this.getById(task.getId());
        if (latest == null || isFinished(latest.getStatus())) {
            log.info("抢占任务失败且任务已结束, taskId={}", task.getId());
            return false;
        }
        return CodeGenTaskStatusEnum.RUNNING.getValue().equals(latest.getStatus());
    }

    private boolean alreadyGenerated(CodeGenTask task) {
        ChatHistory latest = latestHistory(task.getAppId());
        return latest != null
                && ChatHistoryMessageTypeEnum.AI.getValue().equals(latest.getMessageType())
                && !isBeforeTask(latest.getCreateTime(), task.getCreateTime());
    }

    private boolean userMessageAlreadySaved(CodeGenTask task) {
        ChatHistory latest = latestHistory(task.getAppId());
        return latest != null
                && ChatHistoryMessageTypeEnum.USER.getValue().equals(latest.getMessageType())
                && StrUtil.equals(latest.getMessage(), task.getMessage())
                && !isBeforeTask(latest.getCreateTime(), task.getCreateTime());
    }

    private ChatHistory latestHistory(Long appId) {
        if (appId == null) {
            return null;
        }
        QueryWrapper queryWrapper = QueryWrapper.create()
                .eq("appId", appId)
                .orderBy("createTime", false)
                .limit(1);
        List<ChatHistory> latest = chatHistoryService.list(queryWrapper);
        return latest.isEmpty() ? null : latest.get(0);
    }

    private boolean isBeforeTask(LocalDateTime historyTime, LocalDateTime taskTime) {
        if (historyTime == null || taskTime == null) {
            return false;
        }
        return historyTime.isBefore(taskTime);
    }

    private void persistCreateAppId(Long taskId, Long appId) {
        CodeGenTask update = new CodeGenTask();
        update.setAppId(appId);
        this.getMapper().updateByQuery(update, true, QueryWrapper.create().eq("id", taskId));
    }

    private void markDone(Long taskId, Long appId) {
        CodeGenTask update = new CodeGenTask();
        update.setStatus(CodeGenTaskStatusEnum.DONE.getValue());
        if (appId != null) {
            update.setAppId(appId);
        }
        this.getMapper().updateByQuery(update, true, QueryWrapper.create()
                .eq("id", taskId)
                .eq("status", CodeGenTaskStatusEnum.RUNNING.getValue()));
    }

    private boolean casStatus(Long taskId, String fromStatus, String toStatus) {
        CodeGenTask update = new CodeGenTask();
        update.setStatus(toStatus);
        return this.getMapper().updateByQuery(update, true, QueryWrapper.create()
                .eq("id", taskId)
                .eq("status", fromStatus)) > 0;
    }

    private void touchTask(Long taskId) {
        CodeGenTask update = new CodeGenTask();
        update.setUpdateTime(LocalDateTime.now());
        this.getMapper().updateByQuery(update, true, QueryWrapper.create().eq("id", taskId));
    }

    private boolean isFinished(String status) {
        return CodeGenTaskStatusEnum.DONE.getValue().equals(status)
                || CodeGenTaskStatusEnum.FAILED.getValue().equals(status);
    }

    private CodeGenTask findInflightCreate(Long userId) {
        return this.getOne(QueryWrapper.create()
                .eq("userId", userId)
                .eq("taskType", CodeGenTaskTypeEnum.CREATE.getValue())
                .in("status", CodeGenTaskStatusEnum.QUEUED.getValue(), CodeGenTaskStatusEnum.RUNNING.getValue())
                .orderBy("createTime", false)
                .limit(1));
    }

    private CodeGenTask findInflightGenerate(Long appId, String message) {
        return this.getOne(QueryWrapper.create()
                .eq("appId", appId)
                .eq("taskType", CodeGenTaskTypeEnum.GENERATE.getValue())
                .eq("message", message)
                .in("status", CodeGenTaskStatusEnum.QUEUED.getValue(), CodeGenTaskStatusEnum.RUNNING.getValue())
                .orderBy("createTime", false)
                .limit(1));
    }

    private void assertPendingCapacity() {
        long pending = countPending();
        if (pending >= maxPending) {
            throw new BusinessException(ErrorCode.TOO_MANY_REQUEST, "现在排队的人太多了，过一会儿再来");
        }
    }

    private long countPending() {
        return this.count(QueryWrapper.create()
                .in("status", CodeGenTaskStatusEnum.QUEUED.getValue(), CodeGenTaskStatusEnum.RUNNING.getValue()));
    }

    private void resendStaleQueuedTasks() {
        LocalDateTime deadline = LocalDateTime.now().minusSeconds(resendAfterSeconds);
        List<CodeGenTask> staleQueued = this.list(QueryWrapper.create()
                .eq("status", CodeGenTaskStatusEnum.QUEUED.getValue())
                .lt("updateTime", deadline)
                .orderBy("createTime", true)
                .limit(resendBatchSize));
        for (CodeGenTask task : staleQueued) {
            try {
                sendTaskMessage(task);
                log.warn("补发排队任务, taskId={}", task.getId());
            } catch (Exception e) {
                log.error("补发排队任务失败, taskId={}", task.getId(), e);
            }
        }
    }

    private void recoverCompletedRunningTasks() {
        List<CodeGenTask> runningTasks = this.list(QueryWrapper.create()
                .eq("status", CodeGenTaskStatusEnum.RUNNING.getValue())
                .orderBy("updateTime", true)
                .limit(resendBatchSize));
        for (CodeGenTask task : runningTasks) {
            try {
                if (CodeGenTaskTypeEnum.CREATE.getValue().equals(task.getTaskType())
                        && task.getAppId() != null
                        && appService.getById(task.getAppId()) != null) {
                    markDone(task.getId(), task.getAppId());
                    log.warn("创建任务已落应用，补标完成, taskId={}, appId={}", task.getId(), task.getAppId());
                    continue;
                }
                if (CodeGenTaskTypeEnum.GENERATE.getValue().equals(task.getTaskType()) && alreadyGenerated(task)) {
                    markDone(task.getId(), task.getAppId());
                    log.warn("生成任务已写出结果，补标完成, taskId={}, appId={}", task.getId(), task.getAppId());
                }
            } catch (Exception e) {
                log.error("补标已完成任务失败, taskId={}", task.getId(), e);
            }
        }
    }

    private void recoverStaleRunningTasks() {
        LocalDateTime deadline = LocalDateTime.now().minusMinutes(staleRunningMinutes);
        List<CodeGenTask> staleRunning = this.list(QueryWrapper.create()
                .eq("status", CodeGenTaskStatusEnum.RUNNING.getValue())
                .lt("updateTime", deadline)
                .orderBy("updateTime", true)
                .limit(resendBatchSize));
        for (CodeGenTask task : staleRunning) {
            try {
                if (CodeGenTaskTypeEnum.CREATE.getValue().equals(task.getTaskType())
                        && task.getAppId() != null
                        && appService.getById(task.getAppId()) != null) {
                    markDone(task.getId(), task.getAppId());
                    log.warn("回收已创建成功的卡住任务, taskId={}, appId={}", task.getId(), task.getAppId());
                    continue;
                }
                if (CodeGenTaskTypeEnum.GENERATE.getValue().equals(task.getTaskType()) && alreadyGenerated(task)) {
                    markDone(task.getId(), task.getAppId());
                    log.warn("回收已生成成功的卡住任务, taskId={}, appId={}", task.getId(), task.getAppId());
                    continue;
                }
                if (casStatus(task.getId(), CodeGenTaskStatusEnum.RUNNING.getValue(), CodeGenTaskStatusEnum.QUEUED.getValue())) {
                    sendTaskMessage(task);
                    log.warn("卡住的执行中任务已重新入队, taskId={}", task.getId());
                }
            } catch (Exception e) {
                log.error("回收卡住任务失败, taskId={}", task.getId(), e);
            }
        }
    }

    private void logBacklog() {
        long queued = this.count(QueryWrapper.create().eq("status", CodeGenTaskStatusEnum.QUEUED.getValue()));
        long running = this.count(QueryWrapper.create().eq("status", CodeGenTaskStatusEnum.RUNNING.getValue()));
        long pending = queued + running;
        if (pending >= backlogWarnPending) {
            log.warn("生成任务积压, queued={}, running={}, pending={}", queued, running, pending);
        } else if (pending > 0) {
            log.info("生成任务队列, queued={}, running={}", queued, running);
        }
    }

    /**
     * HTML / 多文件会异步写对话历史，稍等落库后再把任务标完成
     */
    private void waitForAiHistory(Long appId) {
        for (int i = 0; i < 10; i++) {
            ChatHistory latest = latestHistory(appId);
            if (latest != null && ChatHistoryMessageTypeEnum.AI.getValue().equals(latest.getMessageType())) {
                return;
            }
            try {
                Thread.sleep(300L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }
}
