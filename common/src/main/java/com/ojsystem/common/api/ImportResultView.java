package com.ojsystem.common.api;

import java.util.List;

/** 导入结果。 */
public record ImportResultView(int imported, long versionId, List<ImportedCaseView> cases) {
}
