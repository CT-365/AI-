package com.ai.summarizer;

import com.formdev.flatlaf.FlatLightLaf;
import javax.swing.*;
import java.awt.*;

public class TextSummarizerApp {
    public static void main(String[] args) {
        // 禁用Stanford CoreNLP文件锁 - 解决"Could not acquire lock(s)"错误
        System.setProperty("edu.stanford.nlp.io.lockFiles", "false");
        System.setProperty("maven.repo.local.lock", "false");
        // 在Swing事件调度线程中运行GUI
        SwingUtilities.invokeLater(() -> {
            try {
                // FlatLaf 现代扁平化主题
                UIManager.setLookAndFeel(new FlatLightLaf());
                // 全局字体统一为默认
                UIManager.put("defaultFont", new Font("微软雅黑", Font.PLAIN, 14));
            } catch (Exception e) {
                e.printStackTrace();
            }

            TextSummarizerGUI app = new TextSummarizerGUI();
            app.setVisible(true);
        });
    }
}
