package com.xr.positiveaicode.service;

import com.mybatisflex.core.service.IService;
import com.xr.positiveaicode.model.dto.app.AppAddRequest;
import com.xr.positiveaicode.model.dto.app.ChatGenRequest;
import com.xr.positiveaicode.model.dto.codegen.CodeGenTaskMessage;
import com.xr.positiveaicode.model.entity.CodeGenTask;
import com.xr.positiveaicode.model.entity.User;
import com.xr.positiveaicode.model.vo.CodeGenTaskVO;

public interface CodeGenTaskService extends IService<CodeGenTask> {

    CodeGenTaskVO submitCreateTask(AppAddRequest appAddRequest, User loginUser);

    CodeGenTaskVO submitGenerateTask(ChatGenRequest chatGenRequest, User loginUser);

    CodeGenTaskVO getTaskForUser(Long taskId, User loginUser);

    void consumeTask(CodeGenTaskMessage taskMessage);

    void markFailed(Long taskId, String errorMessage);

    /**
     * 补发丢失的排队消息，并回收卡住的执行中任务
     */
    void recoverUnfinishedTasks();

    CodeGenTaskVO toVO(CodeGenTask task);
}
