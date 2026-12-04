package com.ojsystem.common.api;

/**
 * 协议错误码。错误码必须区分“凭据错误”与“服务不可用”，
 * 客户端据此给出不同提示（FR-S-01.2、FR-S-12.5）。
 */
public enum ErrorCode {

    PROTOCOL_INVALID_REQUEST(400, "请求格式不正确"),
    SUBMIT_EMPTY_CODE(400, "代码不能为空"),
    SUBMIT_TOO_LARGE(400, "代码超过 128 KB 上限"),
    SUBMIT_INVALID_SOURCE(400, "仅接受不含 package 的 Java 源码"),
    AUTH_BAD_CREDENTIALS(401, "学号或密码错误"),
    AUTH_UNAUTHORIZED(401, "登录已失效，请重新登录"),
    ACCOUNT_DISABLED(401, "账号已被禁用"),
    ACCOUNT_EXISTS(409, "该学号/工号已被注册"),
    AUTH_FORBIDDEN(403, "无权执行该操作"),
    PROBLEM_FIELD_INVALID(400, "题目字段不合法"),
    PROBLEM_NOT_FOUND(404, "题目不存在或尚未发布"),
    TEACHER_PROBLEM_NOT_FOUND(404, "题目不存在"),
    TEACHER_VERSION_NOT_FOUND(404, "题目版本不存在"),
    SUBMISSION_NOT_FOUND(404, "提交不存在"),
    ANALYSIS_NOT_FOUND(404, "分析结果不存在"),
    ANALYSIS_NOT_APPLICABLE(409, "该提交不适用 AI 分析"),
    METHOD_NOT_ALLOWED(405, "请求方法不被支持"),
    NOT_FOUND(404, "接口不存在"),
    SUBMIT_DUPLICATE(409, "该代码已提交，请勿重复提交"),
    DATA_SOURCE_IMMUTABLE(409, "数据来源不可切换，请新建版本"),
    PROBLEM_PUBLISHED_READONLY(409, "已发布版本只读，请新建版本"),
    VERSION_STATE_INVALID(409, "当前版本状态不允许该操作"),
    VERSION_DRAFT_EXISTS(409, "已有未发布版本，请先完成或发布"),
    IMPORT_VALIDATION_FAILED(400, "导入文件校验失败"),
    SCRIPT_VALIDATION_FAILED(400, "脚本校验失败"),
    GENERATE_FAILED(400, "数据生成失败"),
    LIMIT_INVALID(400, "限制配置不合法"),
    PRECHECK_FAILED(409, "发布前置检查未通过"),
    CONFIRM_REQUIRED(400, "必须确认数据与参考解正确"),
    SERVICE_UNAVAILABLE(503, "服务暂不可用，请稍后重试"),
    INTERNAL_ERROR(500, "服务异常，请稍后重试");

    private final int httpStatus;
    private final String defaultMessage;

    ErrorCode(int httpStatus, String defaultMessage) {
        this.httpStatus = httpStatus;
        this.defaultMessage = defaultMessage;
    }

    public int httpStatus() {
        return httpStatus;
    }

    public String defaultMessage() {
        return defaultMessage;
    }
}
