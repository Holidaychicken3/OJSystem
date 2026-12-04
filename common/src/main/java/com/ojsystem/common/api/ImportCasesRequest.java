package com.ojsystem.common.api;

import java.util.List;

/** 批量导入输入输出对。 */
public record ImportCasesRequest(List<CaseFilePayload> files) {
}
