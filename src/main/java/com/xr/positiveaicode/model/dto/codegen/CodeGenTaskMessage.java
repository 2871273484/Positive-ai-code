package com.xr.positiveaicode.model.dto.codegen;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CodeGenTaskMessage implements Serializable {

    private Long taskId;

    private Long userId;

    private Long appId;

    private String taskType;

    private String message;

    private static final long serialVersionUID = 1L;
}
