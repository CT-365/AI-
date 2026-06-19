package com.ai.summarizer;

import edu.stanford.nlp.ling.CoreAnnotations;
import edu.stanford.nlp.ling.CoreLabel;
import edu.stanford.nlp.pipeline.Annotation;
import edu.stanford.nlp.pipeline.StanfordCoreNLP;
import edu.stanford.nlp.util.CoreMap;

import java.util.*;

/**
 * 文本摘要核心类（单例 + 按需加载管道 + 一次标注复用）
 */
public final class TextSummarizer {
    private static volatile TextSummarizer instance;
    private volatile StanfordCoreNLP englishPipeline;
    private volatile StanfordCoreNLP chinesePipeline;

    private static final Set<String> STOP_WORDS = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList(
                    "的", "了", "是", "在", "有", "和", "就", "都",
                    "a", "an", "the", "is", "are", "was", "were", "and", "or", "but"
            ))
    );

    public enum SummaryLength {
        SHORT(0.1), MEDIUM(0.25), LONG(0.4);
        private final double value;
        SummaryLength(double value) { this.value = value; }
        public double getValue() { return value; }
    }

    public enum Language { ENGLISH, CHINESE, AUTO_DETECT }

    private TextSummarizer() {}

    public static TextSummarizer getInstance() {
        if (instance == null) {
            synchronized (TextSummarizer.class) {
                if (instance == null) {
                    instance = new TextSummarizer();
                }
            }
        }
        return instance;
    }

    private StanfordCoreNLP getEnglishPipeline() {
        if (englishPipeline == null) {
            synchronized (this) {
                if (englishPipeline == null) {
                    Properties enProps = new Properties();
                    enProps.setProperty("annotators", "tokenize, ssplit, pos, lemma");
                    englishPipeline = new StanfordCoreNLP(enProps);
                }
            }
        }
        return englishPipeline;
    }

    private StanfordCoreNLP getChinesePipeline() {
        if (chinesePipeline == null) {
            synchronized (this) {
                if (chinesePipeline == null) {
                    Properties zhProps = new Properties();
                    zhProps.setProperty("annotators", "tokenize, ssplit, pos, lemma");
                    zhProps.setProperty("tokenize.language", "zh");
                    zhProps.setProperty("segment.model", "edu/stanford/nlp/models/segmenter/chinese/ctb.gz");
                    zhProps.setProperty("segment.sighanCorporaDict", "edu/stanford/nlp/models/segmenter/chinese/dict-chris6.ser.gz");
                    zhProps.setProperty("segment.serDictionary", "edu/stanford/nlp/models/segmenter/chinese/dict-chris6.ser.gz");
                    chinesePipeline = new StanfordCoreNLP(zhProps);
                }
            }
        }
        return chinesePipeline;
    }

    public Language detectLanguage(String text) {
        int chinese = 0;
        for (int i = 0; i < text.length(); i++) {
            if (Character.UnicodeBlock.of(text.charAt(i)) == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS) {
                chinese++;
            }
        }
        return chinese > 10 ? Language.CHINESE : Language.ENGLISH;
    }

    /**
     * 一次标注，同时提取摘要和关键词
     */
    public SummaryResult summarizeAndExtract(String text, SummaryLength length, Language language) {
        if (text.isBlank()) {
            return new SummaryResult("请输入文本", Collections.emptyList());
        }
        if (language == Language.AUTO_DETECT) {
            language = detectLanguage(text);
        }

        Annotation doc = new Annotation(text);
        StanfordCoreNLP pipeline = language == Language.CHINESE ? getChinesePipeline() : getEnglishPipeline();
        pipeline.annotate(doc);
        List<CoreMap> sentences = doc.get(CoreAnnotations.SentencesAnnotation.class);

        List<String> keywords = extractKeywordsInternal(sentences);
        String summary = length != null ? generateSummary(sentences, length) : "";

        return new SummaryResult(summary, keywords);
    }

    public List<String> extractKeywords(String text, Language lang) {
        return summarizeAndExtract(text, null, lang).keywords;
    }

    public String summarize(String text, SummaryLength length, Language language) {
        if (language == Language.AUTO_DETECT) {
            language = detectLanguage(text);
        }
        return summarizeAndExtract(text, length, language).summary;
    }

    private List<String> extractKeywordsInternal(List<CoreMap> sentences) {
        Map<String, Integer> freqMap = new HashMap<>(32);
        for (CoreMap sentence : sentences) {
            for (CoreLabel token : sentence.get(CoreAnnotations.TokensAnnotation.class)) {
                String word = token.word().toLowerCase().trim();
                if (word.length() > 1 && !STOP_WORDS.contains(word)) {
                    freqMap.put(word, freqMap.getOrDefault(word, 0) + 1);
                }
            }
        }

        List<Map.Entry<String, Integer>> entryList = new ArrayList<>(freqMap.entrySet());
        entryList.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));

        List<String> result = new ArrayList<>(8);
        int limit = Math.min(8, entryList.size());
        for (int i = 0; i < limit; i++) {
            result.add(entryList.get(i).getKey());
        }
        return result;
    }

    private String generateSummary(List<CoreMap> sentences, SummaryLength length) {
        Map<CoreMap, Double> scores = scoreSentences(sentences);
        int selectCount = Math.max(1, (int) (sentences.size() * length.getValue()));

        List<CoreMap> sorted = new ArrayList<>(sentences);
        sorted.sort(Comparator.comparingDouble(scores::get).reversed());

        Set<CoreMap> selected = new HashSet<>(sorted.subList(0, selectCount));

        StringBuilder sb = new StringBuilder(256);
        for (CoreMap s : sentences) {
            if (selected.contains(s)) {
                sb.append(s.get(CoreAnnotations.TextAnnotation.class)).append(" ");
            }
        }
        return sb.toString().trim();
    }

    private Map<CoreMap, Double> scoreSentences(List<CoreMap> sentences) {
        Map<CoreMap, Double> scores = new HashMap<>(sentences.size());
        Map<String, Integer> wordFreq = new HashMap<>(32);

        for (CoreMap s : sentences) {
            for (CoreLabel token : s.get(CoreAnnotations.TokensAnnotation.class)) {
                String word = token.word().toLowerCase();
                if (word.length() > 1 && !STOP_WORDS.contains(word)) {
                    wordFreq.put(word, wordFreq.getOrDefault(word, 0) + 1);
                }
            }
        }

        for (CoreMap s : sentences) {
            double score = 0;
            int wordCount = 0;
            for (CoreLabel token : s.get(CoreAnnotations.TokensAnnotation.class)) {
                String word = token.word().toLowerCase();
                if (word.length() > 1 && !STOP_WORDS.contains(word)) {
                    score += wordFreq.getOrDefault(word, 0);
                    wordCount++;
                }
            }
            if (wordCount > 0) {
                score /= wordCount;
            }
            scores.put(s, score);
        }
        return scores;
    }

    public static class SummaryResult {
        public final String summary;
        public final List<String> keywords;

        SummaryResult(String summary, List<String> keywords) {
            this.summary = summary;
            this.keywords = keywords;
        }
    }
}
