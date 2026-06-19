package com.ai.summarizer;

import java.util.List;

/**
 * 历史记录实体类（轻量化，减少内存占用）
 */
public final class HistoryItem {
    // 成员变量私有化，禁止修改，减少内存变动
    private final String time;
    private final String input;
    private final String summary;
    private final List<String> keywords;

    public HistoryItem(String time, String input, String summary, List<String> keywords) {
        this.time = time;
        this.input = input;
        this.summary = summary;
        // 只读集合，防止外部修改，节约内存
        this.keywords = List.copyOf(keywords);
    }

    // Getter 方法
    public String getTime() {
        return time;
    }

    public String getInput() {
        return input;
    }

    public String getSummary() {
        return summary;
    }

    public List<String> getKeywords() {
        return keywords;
    }
}