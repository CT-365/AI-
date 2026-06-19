package com.ai.summarizer;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.text.BadLocationException;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import java.awt.*;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.Transferable;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class TextSummarizerGUI extends JFrame {
    private static final Font GLOBAL_FONT = new Font("微软雅黑", Font.PLAIN, 14);
    private static final Color BTN_NORMAL = new Color(240, 240, 240);
    private static final Color BTN_HOVER = new Color(210, 230, 255);

    private static final String INPUT_PLACEHOLDER = "请输入或粘贴文本...";
    private static final int MAX_INPUT_LENGTH = 100_000;
    private static final int MAX_HISTORY_CACHE = 50;

    private final ExecutorService translationExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Translate-Task");
        t.setDaemon(true);
        return t;
    });

    private final TextSummarizer summarizer;
    private JTextArea taInput;
    private JTextPane tpOutput;
    private JList<String> historyList;
    private DefaultListModel<String> historyModel;
    private final LinkedHashMap<String, HistoryItem> historyCache;
    private JComboBox<TextSummarizer.SummaryLength> cbLength;
    private JComboBox<TextSummarizer.Language> cbLang;
    private JLabel statusLabel;

    private volatile boolean isTranslating;

    public TextSummarizerGUI() {
        summarizer = TextSummarizer.getInstance();
        historyModel = new DefaultListModel<>();
        historyList = new JList<>(historyModel);
        historyCache = new LinkedHashMap<String, HistoryItem>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, HistoryItem> eldest) {
                return size() > MAX_HISTORY_CACHE;
            }
        };

        DBUtil.initTable();
        loadHistoryFromDB();

        UIManager.put("Label.font", GLOBAL_FONT);
        UIManager.put("Button.font", GLOBAL_FONT);
        UIManager.put("ComboBox.font", GLOBAL_FONT);
        UIManager.put("TextArea.font", GLOBAL_FONT);
        UIManager.put("List.font", GLOBAL_FONT);

        initUI();
    }

    private void loadHistoryFromDB() {
        List<HistoryItem> allHistory = DBUtil.queryAllHistory();
        historyModel.clear();
        historyCache.clear();

        int count = 0;
        for (HistoryItem item : allHistory) {
            if (count++ >= MAX_HISTORY_CACHE) break;
            String title = item.getTime() + " | "
                    + item.getSummary().substring(0, Math.min(30, item.getSummary().length())) + "...";
            historyCache.put(title, item);
            historyModel.addElement(title);
        }
        allHistory = null;
    }

    private void initUI() {
        setTitle("AI文本摘要生成器 | 数据库持久化版");
        setSize(1200, 700);
        setMinimumSize(new Dimension(900, 500));
        setResizable(false);
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setLocationRelativeTo(null);
        getContentPane().setLayout(new BorderLayout(8, 8));
        ((JPanel) getContentPane()).setBorder(new EmptyBorder(8, 8, 8, 8));

        JPanel topPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 5));
        topPanel.setBackground(Color.WHITE);

        cbLength = new JComboBox<>(TextSummarizer.SummaryLength.values());
        cbLang = new JComboBox<>(TextSummarizer.Language.values());

        JButton btnGen = createStyleButton("生成摘要");
        JButton btnCopy = createStyleButton("复制");
        JButton btnClearInput = createStyleButton("清空输入输出");
        JButton btnExport = createStyleButton("导出TXT");
        JButton btnTranslate = createStyleButton("实时中英互译");
        JButton btnClearHis = createStyleButton("清空全部历史");

        topPanel.add(new JLabel("摘要长度："));
        topPanel.add(cbLength);
        topPanel.add(new JLabel("识别语言："));
        topPanel.add(cbLang);
        topPanel.add(btnGen);
        topPanel.add(btnTranslate);
        topPanel.add(btnCopy);
        topPanel.add(btnClearInput);
        topPanel.add(btnExport);
        topPanel.add(btnClearHis);
        getContentPane().add(topPanel, BorderLayout.NORTH);

        JSplitPane splitPane = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT);
        splitPane.setDividerLocation(800);
        splitPane.setDividerSize(6);
        splitPane.setBorder(null);

        JPanel ioPanel = new JPanel();
        ioPanel.setLayout(new BoxLayout(ioPanel, BoxLayout.Y_AXIS));
        ioPanel.setBorder(new EmptyBorder(0, 0, 0, 8));

        taInput = new JTextArea();
        taInput.setLineWrap(true);
        taInput.setWrapStyleWord(true);
        taInput.setBorder(BorderFactory.createLineBorder(Color.GRAY, 1));
        JScrollPane scrollInput = new JScrollPane(taInput);
        scrollInput.setVerticalScrollBarPolicy(JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED);
        ioPanel.add(scrollInput);

        tpOutput = new JTextPane();
        tpOutput.setEditable(false);
        tpOutput.setBorder(BorderFactory.createLineBorder(Color.GRAY, 1));
        JScrollPane scrollOutput = new JScrollPane(tpOutput);
        scrollOutput.setVerticalScrollBarPolicy(JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED);
        ioPanel.add(scrollOutput);

        splitPane.setLeftComponent(ioPanel);

        JPanel historyPanel = new JPanel(new BorderLayout());
        historyPanel.setBorder(new EmptyBorder(0, 8, 0, 0));
        JLabel historyTitle = new JLabel("摘要历史（持久化存储）");
        historyTitle.setFont(new Font("微软雅黑", Font.BOLD, 15));
        historyTitle.setBorder(new EmptyBorder(0, 0, 6, 0));
        historyPanel.add(historyTitle, BorderLayout.NORTH);

        historyList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        JScrollPane scrollHistory = new JScrollPane(historyList);
        historyPanel.add(scrollHistory, BorderLayout.CENTER);
        splitPane.setRightComponent(historyPanel);

        getContentPane().add(splitPane, BorderLayout.CENTER);

        statusLabel = new JLabel("  就绪 | 支持中英文摘要、翻译、历史持久化");
        statusLabel.setBorder(new EmptyBorder(4, 8, 4, 8));
        statusLabel.setBackground(new Color(245, 245, 245));
        statusLabel.setOpaque(true);
        getContentPane().add(statusLabel, BorderLayout.SOUTH);

        btnGen.addActionListener(e -> generateSummary());
        btnClearInput.addActionListener(e -> {
            taInput.setText("");
            tpOutput.setText("");
            statusLabel.setText("  已清空文本");
        });
        btnCopy.addActionListener(e -> copyText());
        btnExport.addActionListener(e -> exportToTxt());
        btnTranslate.addActionListener(e -> translateText());
        btnClearHis.addActionListener(e -> {
            DBUtil.clearAllHistory();
            loadHistoryFromDB();
            statusLabel.setText("  全部历史记录已清空");
            JOptionPane.showMessageDialog(this, "全部历史已清空！");
        });

        historyList.addListSelectionListener(evt -> {
            if (!evt.getValueIsAdjusting()) {
                showHistory();
            }
        });
    }

    private JButton createStyleButton(String text) {
        JButton btn = new JButton(text);
        btn.setBackground(BTN_NORMAL);
        btn.setFocusPainted(false);
        btn.setBorder(BorderFactory.createLineBorder(Color.GRAY, 1));
        btn.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseEntered(MouseEvent e) {
                btn.setBackground(BTN_HOVER);
            }
            @Override
            public void mouseExited(MouseEvent e) {
                btn.setBackground(BTN_NORMAL);
            }
        });
        return btn;
    }

    private void copyText() {
        String content = tpOutput.getText();
        if (content.isBlank()) {
            JOptionPane.showMessageDialog(this, "暂无内容可复制");
            return;
        }
        Clipboard clipboard = Toolkit.getDefaultToolkit().getSystemClipboard();
        clipboard.setContents(new StringSelection(content), null);
        statusLabel.setText("  内容已复制到剪贴板");
        JOptionPane.showMessageDialog(this, "复制成功！");
    }

    private void generateSummary() {
        String input = taInput.getText().trim();
        if (input.isBlank()) {
            JOptionPane.showMessageDialog(this, "请输入文本内容");
            return;
        }
        if (input.length() > MAX_INPUT_LENGTH) {
            JOptionPane.showMessageDialog(this,
                    "输入文本过长（" + input.length() + "字符），请限制在" + MAX_INPUT_LENGTH + "字符以内");
            return;
        }
        statusLabel.setText("  正在生成摘要...");

        TextSummarizer.SummaryLength len = (TextSummarizer.SummaryLength) cbLength.getSelectedItem();
        TextSummarizer.Language lang = (TextSummarizer.Language) cbLang.getSelectedItem();

        // 一次标注，同时提取摘要和关键词
        TextSummarizer.SummaryResult result = summarizer.summarizeAndExtract(input, len, lang);

        showHighlightedText(result.summary, result.keywords);

        String time = LocalDateTime.now().format(DateTimeFormatter.ofPattern("MM-dd HH:mm"));
        HistoryItem item = new HistoryItem(time, input, result.summary, result.keywords);
        DBUtil.insertHistory(item);
        loadHistoryFromDB();

        statusLabel.setText("  摘要生成完成，已保存至历史记录");
    }

    private void showHighlightedText(String text, List<String> keywords) {
        StyledDocument doc = tpOutput.getStyledDocument();
        SimpleAttributeSet highlightAttr = new SimpleAttributeSet();
        StyleConstants.setForeground(highlightAttr, Color.RED);
        StyleConstants.setBold(highlightAttr, true);

        tpOutput.setText("");
        try {
            doc.insertString(0, text, null);
            String lowerText = text.toLowerCase();
            for (String kw : keywords) {
                String lowerKw = kw.toLowerCase();
                int index = 0;
                while ((index = lowerText.indexOf(lowerKw, index)) != -1) {
                    doc.setCharacterAttributes(index, kw.length(), highlightAttr, false);
                    index += kw.length();
                }
            }
        } catch (BadLocationException e) {
            e.printStackTrace();
        }
    }

    private void exportToTxt() {
        String selectKey = historyList.getSelectedValue();
        if (selectKey == null || tpOutput.getText().isBlank()) {
            JOptionPane.showMessageDialog(this, "请先选中一条历史记录！");
            return;
        }
        HistoryItem item = historyCache.get(selectKey);
        if (item == null) return;

        JFileChooser chooser = new JFileChooser();
        chooser.setFileFilter(new FileNameExtensionFilter("文本文档(*.txt)", "txt"));
        if (chooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            File file = chooser.getSelectedFile();
            if (!file.getName().endsWith(".txt")) {
                file = new File(file.getAbsolutePath() + ".txt");
            }
            try (PrintWriter pw = new PrintWriter(new FileWriter(file))) {
                pw.println("生成时间: " + item.getTime());
                pw.println("\n===== 原文 =====");
                pw.println(item.getInput());
                pw.println("\n===== 摘要 =====");
                pw.println(item.getSummary());
                pw.println("\n===== 关键词 =====");
                pw.println(item.getKeywords());
                statusLabel.setText("  文件导出成功");
                JOptionPane.showMessageDialog(this, "导出成功！");
            } catch (IOException e) {
                statusLabel.setText("  文件导出失败");
                JOptionPane.showMessageDialog(this, "导出失败");
            }
        }
    }

    private String decodeUnicode(String str) {
        StringBuilder sb = new StringBuilder(str.length());
        int i = 0;
        while (i < str.length()) {
            char c = str.charAt(i);
            if (c == '\\' && i + 5 < str.length() && str.charAt(i + 1) == 'u') {
                sb.append((char) Integer.parseInt(str.substring(i + 2, i + 6), 16));
                i += 6;
            } else {
                sb.append(c);
                i++;
            }
        }
        return sb.toString();
    }

    private void translateText() {
        String text = taInput.getText().trim();
        if (text.isBlank()) {
            JOptionPane.showMessageDialog(this, "请先输入要翻译的文本");
            return;
        }
        if (isTranslating) {
            JOptionPane.showMessageDialog(this, "正在处理翻译，请稍候！");
            return;
        }

        statusLabel.setText("  正在请求翻译接口...");
        isTranslating = true;

        translationExecutor.execute(() -> {
            HttpURLConnection conn = null;
            BufferedReader br = null;
            try {
                boolean isZh = summarizer.detectLanguage(text) == TextSummarizer.Language.CHINESE;
                String langPair = isZh ? "zh|en" : "en|zh";
                String reqUrl = "https://api.mymemory.translated.net/get?q="
                        + URLEncoder.encode(text, "UTF-8")
                        + "&langpair=" + langPair;

                URL urlObj = new URL(reqUrl);
                conn = (HttpURLConnection) urlObj.openConnection();
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(4000);
                conn.setReadTimeout(4000);

                int responseCode = conn.getResponseCode();
                if (responseCode != 200) {
                    throw new Exception("接口响应异常，错误码：" + responseCode);
                }

                br = new BufferedReader(new InputStreamReader(conn.getInputStream(), "UTF-8"));
                StringBuilder res = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) {
                    res.append(line);
                }

                String json = res.toString();
                if (!json.contains("\"translatedText\":\"")) {
                    throw new Exception("接口返回数据格式异常");
                }
                String rawTrans = json.split("\"translatedText\":\"")[1].split("\"")[0];
                String translated = decodeUnicode(rawTrans);

                SwingUtilities.invokeLater(() -> {
                    tpOutput.setText("翻译结果：\n" + translated);
                    statusLabel.setText("  翻译完成");
                });

            } catch (java.net.SocketTimeoutException e) {
                SwingUtilities.invokeLater(() -> {
                    statusLabel.setText("  翻译超时：境外接口访问不稳定");
                    JOptionPane.showMessageDialog(this, "翻译接口超时！\n原因：国外翻译接口国内网络访问受限\n");
                });
            } catch (Exception e) {
                SwingUtilities.invokeLater(() -> {
                    statusLabel.setText("  翻译请求失败");
                    JOptionPane.showMessageDialog(this, "翻译失败：" + e.getMessage() + "\n国内网络很难稳定访问该海外接口");
                });
            } finally {
                isTranslating = false;
                try {
                    if (br != null) br.close();
                    if (conn != null) conn.disconnect();
                } catch (IOException ignored) {}
            }
        });
    }

    private void showHistory() {
        String selectedTitle = historyList.getSelectedValue();
        if (selectedTitle == null) return;
        HistoryItem item = historyCache.get(selectedTitle);
        if (item == null) return;

        taInput.setText(item.getInput());
        showHighlightedText(item.getSummary(), item.getKeywords());
        statusLabel.setText("  已加载历史记录");
    }
}
