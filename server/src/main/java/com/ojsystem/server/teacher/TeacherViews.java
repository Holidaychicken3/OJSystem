package com.ojsystem.server.teacher;

import com.ojsystem.common.api.ProblemView;
import com.ojsystem.common.api.ScriptView;
import com.ojsystem.common.api.VersionView;
import com.ojsystem.common.model.Problem;
import com.ojsystem.common.model.ProblemVersion;
import com.ojsystem.common.model.ScriptInfo;
import com.ojsystem.common.model.ScriptRole;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** 领域模型到协议视图的转换。 */
final class TeacherViews {

    static ProblemView problem(Problem problem, Integer currentVersionNo) {
        return new ProblemView(problem.id(), problem.title(), problem.statementMd(),
                problem.inputSpec(), problem.outputSpec(), problem.sampleMd(),
                problem.knowledgePoints(), problem.difficulty(), problem.status().name(),
                problem.currentVersionId(), currentVersionNo, problem.createdBy(),
                millis(problem.createdAt()), millis(problem.updatedAt()));
    }

    static VersionView version(ProblemVersion version) {
        List<ScriptView> scripts = new ArrayList<>();
        addScript(scripts, ScriptRole.GENERATOR, version.generatorScript());
        addScript(scripts, ScriptRole.REFERENCE, version.referenceScript());
        addScript(scripts, ScriptRole.CHECKER, version.checkerScript());
        return new VersionView(version.id(), version.problemId(), version.versionNo(),
                version.dataSource().name(), version.status().name(), version.timeLimitMs(),
                version.memoryLimitMb(), version.caseCount(), version.randomSeed(),
                version.dataHash(), scripts, version.checkerCheckPassed(),
                millis(version.checkerCheckedAt()), version.healthCheckPassed(),
                millis(version.healthCheckedAt()), millis(version.frozenAt()), version.createdBy(),
                millis(version.createdAt()), version.confirmedBy(), millis(version.confirmedAt()));
    }

    private static void addScript(List<ScriptView> scripts, ScriptRole role, ScriptInfo info) {
        if (info != null) {
            scripts.add(new ScriptView(role.name(), info.fileName(), info.sizeBytes(),
                    info.sha256()));
        }
    }

    static Long millis(Instant instant) {
        return instant == null ? null : instant.toEpochMilli();
    }

    private TeacherViews() {
    }
}
