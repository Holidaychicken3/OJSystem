package com.ojsystem.server.judge.checker;

import com.ojsystem.common.model.TestCase;
import java.nio.file.Path;

/** 校验器：只判断输出是否正确，不修改状态、不读写数据库。 */
public interface Checker {

    CheckOutcome check(TestCase testCase, String userOutput, Path workRoot, long taskId);

    /** @param systemError 校验器自身故障（崩溃/超时），不得判为学生答案错误 */
    record CheckOutcome(boolean passed, boolean systemError, String reasonCode, String message) {

        public static CheckOutcome pass() {
            return new CheckOutcome(true, false, "NONE", "");
        }

        public static CheckOutcome fail() {
            return new CheckOutcome(false, false, "NONE", "");
        }

        public static CheckOutcome systemError(String message) {
            return new CheckOutcome(false, true, "CHECKER_FAILURE", message);
        }
    }
}
