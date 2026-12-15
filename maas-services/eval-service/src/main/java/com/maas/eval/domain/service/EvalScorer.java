/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.eval.domain.service;

import com.maas.eval.domain.vo.EvalMethod;

/**
 * 打分器（领域纯逻辑）。
 *
 * <p>分层：domain。归一化（去空白、小写）后比对，返回是否命中。</p>
 */
public final class EvalScorer {

    private EvalScorer() {
    }

    /**
     * 判定单样本是否通过。
     *
     * @param method   打分方法
     * @param expected 期望答案
     * @param actual   模型输出，可空
     * @return 命中返回 true
     */
    public static boolean hit(EvalMethod method, String expected, String actual) {
        if (expected == null || actual == null) {
            return false;
        }
        String exp = expected.strip().toLowerCase();
        String act = actual.strip();
        if (method == EvalMethod.CONTAINS) {
            return act.toLowerCase().contains(exp);
        }
        if (method == EvalMethod.CHOICE) {
            return firstChoice(act).equals(exp);
        }
        return exp.equals(act.toLowerCase());
    }

    /** 取输出首个 A/B/C/D 选项字母（忽略 Markdown/标点前缀）；无则返回空串。 */
    private static String firstChoice(String actual) {
        String text = actual.strip().replaceFirst("^[\\s\\[\\(\"'`*]+", "");
        if (text.isEmpty()) {
            return "";
        }
        char first = text.charAt(0);
        if (first < 'A' || first > 'D') {
            return "";
        }
        if (text.length() > 1 && Character.isLetter(text.charAt(1))) {
            return "";
        }
        return String.valueOf(Character.toLowerCase(first));
    }
}
