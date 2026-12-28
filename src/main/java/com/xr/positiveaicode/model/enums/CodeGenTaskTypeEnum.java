package com.xr.positiveaicode.model.enums;

import lombok.Getter;

@Getter
public enum CodeGenTaskTypeEnum {

    CREATE("创建应用", "CREATE"),
    GENERATE("生成代码", "GENERATE");

    private final String text;
    private final String value;

    CodeGenTaskTypeEnum(String text, String value) {
        this.text = text;
        this.value = value;
    }
}
