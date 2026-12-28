package com.xr.positiveaicode.model.vo;

import lombok.Data;

import java.io.Serializable;

@Data
public class CodeGenTaskVO implements Serializable {

    /**
     * 任务 id，前端按字符串使用，避免雪花 id 精度丢失
     */
    private String taskId;

    private String status;

    private String taskType;

    /**
     * 应用 id，创建任务完成后才有
     */
    private String appId;

    private String errorMessage;

    private static final long serialVersionUID = 1L;
}
