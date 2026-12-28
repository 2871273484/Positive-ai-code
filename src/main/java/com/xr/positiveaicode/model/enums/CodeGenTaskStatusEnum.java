package com.xr.positiveaicode.model.enums;

import lombok.Getter;

@Getter
public enum CodeGenTaskStatusEnum {

    QUEUED("排队中", "QUEUED"),
    RUNNING("执行中", "RUNNING"),
    DONE("已完成", "DONE"),
    FAILED("失败", "FAILED");

    private final String text;
    private final String value;

    CodeGenTaskStatusEnum(String text, String value) {
        this.text = text;
        this.value = value;
    }
}
