package com.maas.common.task.lifecycle;

/** 非法状态转换异常。 */
public class IllegalTransitionException extends RuntimeException {

    public IllegalTransitionException(String message) {
        super(message);
    }
}
