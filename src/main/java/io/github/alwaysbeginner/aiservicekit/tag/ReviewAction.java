package io.github.alwaysbeginner.aiservicekit.tag;

import java.util.List;

/**
 * 三种审核动作对称性很差的，而这份不对称正是重点所在：通过会让词典变大，
 * 驳回绝不能碰用户已有的标签，合并则要在下掉源词的同时不把用过它的人变成孤儿。
 */
public enum ReviewAction {
    /** 写进词典、更新 use_count、重跑等待中的候选。 */
    APPROVE,
    /** 只改待审那一行的状态，用户身上的标签原样不动。 */
    REJECT,
    /** 把目标标签改写成标准名，逻辑删除源词。 */
    MERGE
}
