package com.maas.eval.domain.service;

import com.maas.eval.domain.vo.EvalMethod;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 打分器单测。 */
class EvalScorerTest {

    @Test
    @DisplayName("exact 归一化匹配")
    void exactMatch() {
        assertTrue(EvalScorer.hit(EvalMethod.EXACT, "Hello", " hello "));
        assertFalse(EvalScorer.hit(EvalMethod.EXACT, "hello", "hello world"));
    }

    @Test
    @DisplayName("contains 包含匹配")
    void containsMatch() {
        assertTrue(EvalScorer.hit(EvalMethod.CONTAINS, "北京", "中国的首都是北京。"));
        assertFalse(EvalScorer.hit(EvalMethod.CONTAINS, "上海", "中国的首都是北京。"));
    }

    @Test
    void choiceUsesFirstLetter() {
        assertTrue( EvalScorer.hit(EvalMethod.CHOICE, "D", "D. False, True\n\nExplanation: ..."));
        assertTrue( EvalScorer.hit(EvalMethod.CHOICE, "a", "**A.** option one"));
        assertFalse( EvalScorer.hit(EvalMethod.CHOICE, "B", "The answer is D"));
        assertFalse( EvalScorer.hit(EvalMethod.CHOICE, "A", "a group has elements"));
    }
}
