package com.janeluo.launcher.ui.voice;

/**
 * 空态建议词策略（Spec §9 / A15）。
 *
 * 只在没有任何轮次时出现：第一次用语音的人需要知道"能说什么"。
 * 内容保持短（≤8 字）、覆盖四类高频能力，点一下就走通完整链路。
 */
public final class SuggestionProvider {
    private static final String[] INITIAL = {
            "打开空调", "导航回家", "来首轻音乐", "我有点热"
    };

    public static String[] initial() {
        return INITIAL.clone();
    }

    private SuggestionProvider() {}
}
