package com.ojsystem.common;

/**
 * 系统级常量。仅存放各模块共用的静态信息，不承载业务逻辑。
 */
public final class AppInfo {

    /** 产品名称，用于窗口标题与提示文案。 */
    public static final String NAME = "智能编程教学平台";

    /** 英文标识，用于健康检查等对编码敏感的文本输出。 */
    public static final String ARTIFACT = "OJSystem";

    /** 版本号，随发布流程变更。 */
    public static final String VERSION = "0.1.0";

    private AppInfo() {
    }
}
