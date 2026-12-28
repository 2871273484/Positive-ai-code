package com.xr.positiveaicode.model.dto.app;

import lombok.Data;

import java.io.Serializable;

@Data
public class ChatGenRequest implements Serializable {

    private Long appId;

    private String message;

    private static final long serialVersionUID = 1L;
}
